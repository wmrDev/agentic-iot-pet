#include "pairing.h"

#include <stdatomic.h>
#include <inttypes.h>
#include <stdio.h>
#include <string.h>

#include "authority.h"
#include "cJSON.h"
#include "credentials.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "mbedtls/base64.h"
#include "mbedtls/constant_time.h"
#include "mbedtls/platform_util.h"
#include "mbedtls/sha256.h"

#define OFFER_MS 60000
#define TOUCH_MS 15000
#define RESULT_MS 30000
#define HISTORY_SIZE 64
#define TOKEN_SIZE (CREDENTIAL_LENGTH + 1)

typedef enum {
    OFFER_NONE, OFFER_ACTIVE, OFFER_EXPIRED, OFFER_RESERVED, OFFER_CONSUMED,
} offer_state_t;

typedef struct {
    offer_state_t state;
    uint32_t serial;
    uint32_t deadline;
    char kind[8];
    char secret[TOKEN_SIZE];
    uint8_t hash[32];
} offer_t;

typedef struct {
    char request_id[PET_UUID_SIZE];
    char name[33];
    uint8_t body_hash[32];
    char client_id[PET_UUID_SIZE];
    char credential[TOKEN_SIZE];
    const char *code;
} reservation_t;

typedef struct {
    char request_id[PET_UUID_SIZE];
    uint8_t body_hash[32];
    const char *code;
    union {
        uint32_t offer_serial;
        struct {
            authority_snapshot_t state;
            char owner[PET_UUID_SIZE];
        } revocation;
    };
} cached_reply_t;

typedef struct {
    char id[PET_UUID_SIZE];
    int sequence;
    unsigned next;
    cached_reply_t replies[HISTORY_SIZE];
} history_t;

typedef enum { TOUCH_NONE, TOUCH_PAIR, TOUCH_REVOKE } touch_type_t;

typedef struct {
    touch_type_t type;
    uint32_t reserved_at;
    uint32_t pressed_at;
    bool pressed;
    history_t *requester;
    char target[PET_UUID_SIZE];
    cached_reply_t revoke;
} touch_t;

static SemaphoreHandle_t s_lock;
static esp_timer_handle_t s_cleanup_timer;
static uint32_t (*s_clock)(void);
static bool s_clock_injected;
static offer_t s_offer;
static uint32_t s_serial;
static char s_usb_request[PET_UUID_SIZE];
static char s_usb_kind[8];
static uint32_t s_usb_serial;
static reservation_t s_pair;
static uint32_t s_final_at;
static touch_t s_touch;
static atomic_bool s_touch_waiting;
static history_t s_history[CLIENT_LIMIT];
static int64_t s_physical_press_ms = -1;

static uint32_t monotonic_ms(void)
{
    return esp_timer_get_time() / 1000;
}

static int64_t authority_now_ms(void)
{
    return s_clock_injected ? s_clock() : esp_timer_get_time() / 1000;
}

static bool reached(uint32_t now, uint32_t deadline)
{
    return (int32_t)(now - deadline) >= 0;
}

static void cache(history_t *history, const cached_reply_t *reply)
{
    history->replies[history->next] = *reply;
    history->next = (history->next + 1) % HISTORY_SIZE;
}

static void finish_pair(const char *code, uint32_t at)
{
    s_offer.state = OFFER_CONSUMED;
    s_pair.code = code;
    s_final_at = at;
}

static void refresh(uint32_t now)
{
    if (s_offer.state == OFFER_ACTIVE && reached(now, s_offer.deadline)) {
        s_offer.state = OFFER_EXPIRED;
        mbedtls_platform_zeroize(s_offer.secret, sizeof(s_offer.secret));
    }
    if (s_touch.type != TOUCH_NONE && reached(now, s_touch.reserved_at + TOUCH_MS)) {
        if (s_touch.type == TOUCH_PAIR) {
            finish_pair("CONFIRMATION_EXPIRED", s_touch.reserved_at + TOUCH_MS);
        } else {
            s_touch.revoke.code = "CONFIRMATION_EXPIRED";
            cache(s_touch.requester, &s_touch.revoke);
        }
        s_touch = (touch_t){0};
    }
    if (s_offer.state == OFFER_CONSUMED && s_pair.request_id[0] &&
        reached(now, s_final_at + RESULT_MS)) {
        mbedtls_platform_zeroize(&s_pair, sizeof(s_pair));
    }
}

static void unlock(void)
{
    if (s_cleanup_timer) {
        uint32_t now = s_clock();
        refresh(now);
        uint32_t delay = UINT32_MAX;
        if (s_offer.state == OFFER_ACTIVE) {
            delay = s_offer.deadline - now;
        }
        if (s_touch.type != TOUCH_NONE && s_touch.reserved_at + TOUCH_MS - now < delay) {
            delay = s_touch.reserved_at + TOUCH_MS - now;
        }
        if (s_offer.state == OFFER_CONSUMED && s_pair.request_id[0] &&
            s_final_at + RESULT_MS - now < delay) {
            delay = s_final_at + RESULT_MS - now;
        }
        esp_timer_stop(s_cleanup_timer);
        if (delay != UINT32_MAX) {
            esp_timer_start_once(s_cleanup_timer, (uint64_t)delay * 1000);
        }
    }
    atomic_store(&s_touch_waiting, s_touch.type != TOUCH_NONE);
    xSemaphoreGive(s_lock);
}

static void cleanup(void *arg)
{
    (void)arg;
    xSemaphoreTake(s_lock, portMAX_DELAY);
    unlock();
}

esp_err_t pairing_init(uint32_t (*clock_ms)(void))
{
    if (s_lock == NULL) {
        s_lock = xSemaphoreCreateMutex();
        if (s_lock == NULL) {
            return ESP_ERR_NO_MEM;
        }
    }
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (s_cleanup_timer) {
        esp_timer_stop(s_cleanup_timer);
    }
    s_clock = clock_ms ? clock_ms : monotonic_ms;
    s_clock_injected = clock_ms != NULL;
    authority_reset();
    mbedtls_platform_zeroize(&s_offer, sizeof(s_offer));
    mbedtls_platform_zeroize(&s_pair, sizeof(s_pair));
    memset(&s_touch, 0, sizeof(s_touch));
    memset(s_history, 0, sizeof(s_history));
    s_usb_request[0] = 0;
    s_usb_serial = 0;
    s_serial = 0;
    s_physical_press_ms = -1;
    esp_err_t err = ESP_OK;
    if (!clock_ms && !s_cleanup_timer) {
        const esp_timer_create_args_t timer = {.callback = cleanup, .name = "pairing_cleanup"};
        err = esp_timer_create(&timer, &s_cleanup_timer);
    }
    xSemaphoreGive(s_lock);
    return err;
}

static bool random_token(char out[TOKEN_SIZE])
{
    uint8_t random[32];
    uint8_t encoded[45];
    size_t len = 0;
    esp_fill_random(random, sizeof(random));
    int err = mbedtls_base64_encode(encoded, sizeof(encoded), &len, random, sizeof(random));
    if (err == 0 && len == 44) {
        for (size_t i = 0; i < CREDENTIAL_LENGTH; ++i) {
            out[i] = encoded[i] == '+' ? '-' : encoded[i] == '/' ? '_' : (char)encoded[i];
        }
        out[CREDENTIAL_LENGTH] = 0;
    }
    mbedtls_platform_zeroize(random, sizeof(random));
    mbedtls_platform_zeroize(encoded, sizeof(encoded));
    return err == 0 && len == 44;
}

static bool digest(const char *bytes, size_t len, uint8_t out[32])
{
    return mbedtls_sha256((const unsigned char *)bytes, len, out, 0) == 0;
}

static const char *issue(const char *kind, uint32_t now, size_t count)
{
    if (s_touch.type != TOUCH_NONE) {
        return "CONFIRMATION_BUSY";
    }
    if (count >= CLIENT_LIMIT) {
        return "CLIENT_LIMIT_REACHED";
    }
    offer_t offer = {.state = OFFER_ACTIVE, .deadline = now + OFFER_MS};
    if (!random_token(offer.secret) || !digest(offer.secret, CREDENTIAL_LENGTH, offer.hash)) {
        mbedtls_platform_zeroize(&offer, sizeof(offer));
        return "STORAGE_FAILED";
    }
    strcpy(offer.kind, kind);
    if (++s_serial == 0) {
        ++s_serial;
    }
    offer.serial = s_serial;
    mbedtls_platform_zeroize(&s_pair, sizeof(s_pair));
    s_offer = offer;
    mbedtls_platform_zeroize(&offer, sizeof(offer));
    return NULL;
}

static const char *offer_status(uint32_t serial)
{
    if (serial != s_offer.serial) {
        return "OFFER_CONSUMED";
    }
    if (s_offer.state == OFFER_EXPIRED || s_offer.state == OFFER_NONE) {
        return "OFFER_EXPIRED";
    }
    return s_offer.state == OFFER_ACTIVE ? NULL : "OFFER_CONSUMED";
}

static void format_offer(const device_identity_t *identity, const char *host, uint32_t now,
                         char *reply, size_t capacity)
{
    snprintf(reply, capacity,
             "{\"version\":1,\"device_id\":\"%s\",\"fingerprint\":\"%s\",\"host\":\"%s\","
             "\"port\":%d,\"client_kind\":\"%s\",\"secret\":\"%s\",\"expires_in_ms\":%" PRIu32 "}",
             identity->device_id, identity->fingerprint, host, PET_HTTPS_PORT, s_offer.kind,
             s_offer.secret, s_offer.deadline - now);
}

const char *pairing_usb_offer(const device_identity_t *identity, const char *host,
                              const char *request_id, const char *kind, char reply[API_REPLY_SIZE])
{
    xSemaphoreTake(s_lock, portMAX_DELAY);
    uint32_t now = s_clock();
    refresh(now);
    size_t count;
    const char *code;
    if (credentials_count(&count) != ESP_OK) {
        code = "STORAGE_FAILED";
    } else if (count) {
        code = "ALREADY_PAIRED";
    } else if (!host) {
        code = "NETWORK_REQUIRED";
    } else if (strcmp(request_id, s_usb_request) == 0) {
        code = strcmp(kind, s_usb_kind) == 0 ? offer_status(s_usb_serial) : "ID_CONFLICT";
    } else {
        code = issue(kind, now, count);
        if (!code) {
            strcpy(s_usb_request, request_id);
            strcpy(s_usb_kind, kind);
            s_usb_serial = s_offer.serial;
        }
    }
    if (!code) {
        format_offer(identity, host, now, reply, API_REPLY_SIZE);
    }
    unlock();
    return code;
}

static const char *revoke_client(const char *target, cached_reply_t *result)
{
    esp_err_t err = credentials_revoke(target);
    if (err != ESP_OK) {
        return err == ESP_ERR_NOT_FOUND ? "UNKNOWN_CLIENT" : "STORAGE_FAILED";
    }
    authority_revoke(target, authority_now_ms());
    result->revocation.state = authority_snapshot(authority_now_ms(), result->revocation.owner);
    for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
        if (strcmp(s_history[i].id, target) == 0) {
            memset(&s_history[i], 0, sizeof(s_history[i]));
        }
    }
    if (s_touch.type == TOUCH_REVOKE && !s_touch.requester->id[0]) {
        s_touch = (touch_t){0};
    }
    if (strcmp(s_pair.client_id, target) == 0) {
        mbedtls_platform_zeroize(&s_pair, sizeof(s_pair));
    }
    return NULL;
}

bool pairing_touch_pending(void)
{
    if (!s_lock) {
        return false;
    }
    if (xSemaphoreTake(s_lock, 0) != pdTRUE) {
        return atomic_load(&s_touch_waiting);
    }
    refresh(s_clock());
    bool pending = s_touch.type != TOUCH_NONE;
    atomic_store(&s_touch_waiting, pending);
    xSemaphoreGive(s_lock);
    return pending;
}

void pairing_note_press(uint32_t now_ms)
{
    if (!s_lock) {
        return;
    }
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (s_touch.type != TOUCH_NONE && (int32_t)(now_ms - s_touch.reserved_at) > 0 &&
        !reached(now_ms, s_touch.reserved_at + TOUCH_MS)) {
        s_touch.pressed = true;
        s_touch.pressed_at = now_ms;
    }
    xSemaphoreGive(s_lock);
}

void pairing_confirm_touch(uint32_t now_ms)
{
    if (!s_lock) {
        return;
    }
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (s_touch.type != TOUCH_NONE && s_touch.pressed && reached(now_ms, s_touch.pressed_at) &&
        !reached(now_ms, s_touch.reserved_at + TOUCH_MS)) {
        if (s_touch.type == TOUCH_PAIR) {
            identity_generate_uuid(s_pair.client_id);
            bool saved = random_token(s_pair.credential) &&
                         credentials_register(s_pair.client_id, s_offer.kind, s_pair.name,
                                              s_pair.credential) == ESP_OK;
            if (!saved) {
                mbedtls_platform_zeroize(s_pair.credential, sizeof(s_pair.credential));
            }
            finish_pair(saved ? NULL : "STORAGE_FAILED", saved ? now_ms : s_clock());
        } else {
            s_touch.revoke.code = revoke_client(s_touch.target, &s_touch.revoke);
            cache(s_touch.requester, &s_touch.revoke);
        }
        s_touch = (touch_t){0};
    }
    refresh(s_clock());
    unlock();
}

bool pairing_filter_touch(const gesture_detector_t *gestures, bool pressed, bool pending,
                          int64_t now_ms)
{
    if (s_physical_press_ms >= 0) {
        if (!pressed) {
            const int64_t held_ms = now_ms - s_physical_press_ms;
            s_physical_press_ms = -1;
            if (held_ms <= gestures->windows.tap_max_ms) {
                pairing_confirm_touch((uint32_t)now_ms);
            }
        }
        // A press that belonged to pairing stays out of local gestures after expiry.
        return false;
    }
    if (pressed && pending && !gestures->pressed) {
        s_physical_press_ms = now_ms;
        pairing_note_press((uint32_t)now_ms);
        return false;
    }
    return pressed;
}

static const char *field(const cJSON *root, const char *name)
{
    return cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, name));
}

static size_t reply_header(char reply[API_REPLY_SIZE], const char *request_id, const char *status,
                           const char *code)
{
    char id[PET_UUID_SIZE + 2] = "null";
    char error[40] = "null";
    if (request_id) {
        snprintf(id, sizeof(id), "\"%s\"", request_id);
    }
    if (code) {
        snprintf(error, sizeof(error), "\"%s\"", code);
    }
    return snprintf(reply, API_REPLY_SIZE,
                    "{\"version\":1,\"request_id\":%s,\"status\":\"%s\",\"code\":%s",
                    id, status, error);
}

static int reject(api_route_t route, const char *id, int status, const char *code,
                  char reply[API_REPLY_SIZE])
{
    if (status == 401) {
        api_state_reply(false, NULL, 0, reply);
        return 401;
    }
    size_t used = reply_header(reply, id, "rejected", code);
    strcpy(reply + used, route == API_PAIR ? ",\"confirmation\":null,\"pairing\":null}" :
                         route == API_OFFERS ? ",\"offer\":null}" : ",\"state\":null}");
    return status;
}

static int pending(api_route_t route, const char *id, uint32_t now, char reply[API_REPLY_SIZE])
{
    size_t used = reply_header(reply, id, "pending_confirmation", NULL);
    snprintf(reply + used, API_REPLY_SIZE - used,
             ",\"confirmation\":{\"expires_in_ms\":%" PRIu32 "},\"%s\":null}",
             s_touch.reserved_at + TOUCH_MS - now, route == API_PAIR ? "pairing" : "state");
    return 202;
}

static int pair_request(const device_identity_t *identity, const cJSON *root, const char *id,
                        const char *body, size_t len, uint32_t now, char reply[API_REPLY_SIZE])
{
    const char *device = field(root, "device_id");
    const char *secret = field(root, "secret");
    const char *name = field(root, "client_name");
    if (cJSON_GetArraySize(root) != 5 || !identity_uuid_valid(device) || !secret ||
        strlen(secret) != CREDENTIAL_LENGTH ||
        strspn(secret, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-") != CREDENTIAL_LENGTH ||
        !credentials_name_valid(name)) {
        return reject(API_PAIR, id, 400, "INVALID_MESSAGE", reply);
    }
    if (strcmp(device, identity->device_id) != 0) {
        return reject(API_PAIR, id, 409, "DEVICE_MISMATCH", reply);
    }
    uint8_t hash[32];
    if (!digest(body, len, hash)) {
        return reject(API_PAIR, id, 500, "STORAGE_FAILED", reply);
    }
    if (strcmp(id, s_pair.request_id) == 0) {
        const bool exact = mbedtls_ct_memcmp(hash, s_pair.body_hash, sizeof(hash)) == 0;
        mbedtls_platform_zeroize(hash, sizeof(hash));
        if (!exact) {
            return reject(API_PAIR, id, 409, "ID_CONFLICT", reply);
        }
        if (s_offer.state == OFFER_RESERVED) {
            return pending(API_PAIR, id, now, reply);
        }
        if (s_pair.code) {
            return reject(API_PAIR, id, strcmp(s_pair.code, "STORAGE_FAILED") == 0 ? 500 : 409,
                          s_pair.code, reply);
        }
        size_t used = reply_header(reply, id, "applied", NULL);
        snprintf(reply + used, API_REPLY_SIZE - used,
                 ",\"confirmation\":null,\"pairing\":{\"client_id\":\"%s\","
                 "\"client_kind\":\"%s\",\"credential\":\"%s\"}}",
                 s_pair.client_id, s_offer.kind, s_pair.credential);
        return 200;
    }
    uint8_t secret_hash[32] = {0};
    bool match = digest(secret, CREDENTIAL_LENGTH, secret_hash) &&
                 mbedtls_ct_memcmp(secret_hash, s_offer.hash, sizeof(secret_hash)) == 0;
    mbedtls_platform_zeroize(secret_hash, sizeof(secret_hash));

    int status = 409;
    const char *code = NULL;
    size_t count;
    if (s_offer.state == OFFER_NONE || !match) {
        status = 401;
        code = "UNAUTHENTICATED";
    } else if (s_offer.state == OFFER_EXPIRED) {
        s_offer.state = OFFER_NONE;
        mbedtls_platform_zeroize(s_offer.hash, sizeof(s_offer.hash));
        code = "OFFER_EXPIRED";
    } else if (s_offer.state != OFFER_ACTIVE) {
        code = "OFFER_CONSUMED";
    } else if (credentials_count(&count) != ESP_OK) {
        status = 500;
        code = "STORAGE_FAILED";
    } else if (count >= CLIENT_LIMIT) {
        code = "CLIENT_LIMIT_REACHED";
    } else if (s_touch.type != TOUCH_NONE || pet_app_confirmation_pending(authority_now_ms())) {
        code = "CONFIRMATION_BUSY";
    }
    if (!code) {
        strcpy(s_pair.request_id, id);
        strcpy(s_pair.name, name);
        memcpy(s_pair.body_hash, hash, sizeof(hash));
        s_touch = (touch_t){.type = TOUCH_PAIR, .reserved_at = now};
        s_offer.state = OFFER_RESERVED;
        mbedtls_platform_zeroize(s_offer.secret, sizeof(s_offer.secret));
    }
    mbedtls_platform_zeroize(hash, sizeof(hash));
    return code ? reject(API_PAIR, id, status, code, reply) : pending(API_PAIR, id, now, reply);
}

static history_t *history_for(const char *id)
{
    history_t *empty = NULL;
    for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
        if (strcmp(id, s_history[i].id) == 0) {
            return &s_history[i];
        }
        if (!s_history[i].id[0]) {
            empty = &s_history[i];
        }
    }
    if (empty) {
        strcpy(empty->id, id);
    }
    return empty;
}

static int managed_reply(api_route_t route, const device_identity_t *identity, const char *host,
                         const cached_reply_t *result, uint32_t now, char reply[API_REPLY_SIZE])
{
    const char *id = result->request_id;
    const char *code = result->code;
    if (route == API_OFFERS && !code) {
        code = offer_status(result->offer_serial);
        if (!code && !host) {
            code = "NETWORK_REQUIRED";
        }
    }
    if (code) {
        return reject(route, id, strcmp(code, "STORAGE_FAILED") == 0 ? 500 : 409, code, reply);
    }
    size_t used = reply_header(reply, id, "applied", NULL);
    if (route == API_OFFERS) {
        strcpy(reply + used, ",\"offer\":");
        used += strlen(",\"offer\":");
        format_offer(identity, host, now, reply + used, API_REPLY_SIZE - used - 1);
    } else {
        strcpy(reply + used, ",\"state\":");
        used += strlen(",\"state\":");
        authority_format_state(reply + used, API_REPLY_SIZE - used - 1, identity->boot_id,
                               result->revocation.owner, result->revocation.state);
    }
    strcat(reply, "}");
    return 200;
}

static int managed_request(api_route_t route, const device_identity_t *identity, const char *host,
                           const cJSON *root, const char *id, const char *principal, uint32_t now,
                           char reply[API_REPLY_SIZE])
{
    const char *client = field(root, "client_id");
    const char *boot = field(root, "boot_id");
    const cJSON *seq = cJSON_GetObjectItemCaseSensitive(root, "sequence");
    const bool issuing = route == API_OFFERS;
    const char *value = field(root, issuing ? "client_kind" : "target_client_id");
    if (cJSON_GetArraySize(root) != 6 || !identity_uuid_valid(client) || !identity_uuid_valid(boot) ||
        !cJSON_IsNumber(seq) || seq->valuedouble < 1 || seq->valuedouble > INT32_MAX ||
        !(issuing ? credentials_kind_valid(value) : identity_uuid_valid(value))) {
        return reject(route, id, 400, "INVALID_MESSAGE", reply);
    }
    if (strcmp(client, principal) != 0) {
        return reject(route, id, 403, "CLIENT_MISMATCH", reply);
    }
    if (strcmp(boot, identity->boot_id) != 0) {
        return reject(route, id, 409, "STALE_BOOT", reply);
    }
    history_t *history = history_for(client);
    cached_reply_t result = {0};
    strcpy(result.request_id, id);
    // Validation already fixed every field other than the operation, sequence and its argument.
    char content[64];
    int length = snprintf(content, sizeof(content), "%d:%d:%s", route, seq->valueint, value);
    if (!history || !digest(content, length, result.body_hash)) {
        return reject(route, id, 500, "STORAGE_FAILED", reply);
    }
    if (s_touch.type == TOUCH_REVOKE && s_touch.requester == history &&
        strcmp(s_touch.revoke.request_id, id) == 0) {
        return mbedtls_ct_memcmp(result.body_hash, s_touch.revoke.body_hash, 32) == 0 ?
               pending(route, id, now, reply) : reject(route, id, 409, "ID_CONFLICT", reply);
    }
    for (size_t i = 0; i < HISTORY_SIZE; ++i) {
        const cached_reply_t *previous = &history->replies[i];
        if (strcmp(previous->request_id, id) == 0) {
            if (mbedtls_ct_memcmp(previous->body_hash, result.body_hash, 32) != 0) {
                return reject(route, id, 409, "ID_CONFLICT", reply);
            }
            return managed_reply(route, identity, host, previous, now, reply);
        }
    }
    if (seq->valueint <= history->sequence) {
        return reject(route, id, 409, "STALE_SEQUENCE", reply);
    }
    history->sequence = seq->valueint;

    client_info_t clients[CLIENT_LIMIT];
    size_t count;
    if (credentials_list(clients, &count) != ESP_OK) {
        result.code = "STORAGE_FAILED";
    } else if (issuing) {
        result.code = host ? issue(value, now, count) : "NETWORK_REQUIRED";
        if (!result.code) {
            result.offer_serial = s_offer.serial;
        }
    } else if (strcmp(value, principal) == 0) {
        result.code = revoke_client(value, &result);
        if (!result.code) {
            return managed_reply(route, identity, host, &result, now, reply);
        }
    } else {
        bool found = false;
        for (size_t i = 0; i < count; ++i) {
            found |= strcmp(clients[i].id, value) == 0;
        }
        if (!found) {
            result.code = "UNKNOWN_CLIENT";
        } else if (s_touch.type != TOUCH_NONE || pet_app_confirmation_pending(authority_now_ms())) {
            result.code = "CONFIRMATION_BUSY";
        } else {
            s_touch = (touch_t){.type = TOUCH_REVOKE, .reserved_at = now,
                                .requester = history, .revoke = result};
            strcpy(s_touch.target, value);
            return pending(route, id, now, reply);
        }
    }
    cache(history, &result);
    return managed_reply(route, identity, host, &result, now, reply);
}

static int list_clients(const char *principal, char reply[API_REPLY_SIZE])
{
    client_info_t clients[CLIENT_LIMIT];
    size_t count;
    if (credentials_list(clients, &count) != ESP_OK) {
        return reject(API_CLIENTS, NULL, 500, "STORAGE_FAILED", reply);
    }
    strcpy(reply, "{\"version\":1,\"clients\":[");
    size_t used = strlen(reply);
    for (size_t i = 0; i < count; ++i) {
        const client_info_t *client = &clients[i];
        used += snprintf(reply + used, API_REPLY_SIZE - used,
                         "%s{\"client_id\":\"%s\",\"client_kind\":\"%s\","
                         "\"client_name\":\"%s\",\"self\":%s}", i ? "," : "",
                         client->id, client->kind, client->name,
                         strcmp(client->id, principal) == 0 ? "true" : "false");
    }
    strcpy(reply + used, "]}");
    return 200;
}

int pairing_process(api_route_t route, const device_identity_t *identity, const char *host,
                    const char *bearer, const char *body, size_t len, char reply[API_REPLY_SIZE])
{
    xSemaphoreTake(s_lock, portMAX_DELAY);
    uint32_t now = s_clock();
    refresh(now);
    char principal[PET_UUID_SIZE];
    int status;
    if (route != API_PAIR && !credentials_identify(bearer, principal)) {
        status = reject(route, NULL, 401, "UNAUTHENTICATED", reply);
    } else if (api_authority_route(route)) {
        status = authority_process(route, identity->boot_id, principal, s_touch.type != TOUCH_NONE,
                                   authority_now_ms, body, len, reply);
    } else if (route == API_CLIENTS) {
        status = list_clients(principal, reply);
    } else {
        cJSON *root = NULL;
        if (api_flat_json(body, len)) {
            const char *end = NULL;
            root = cJSON_ParseWithLengthOpts(body, len, &end, false);
            while (root && end < body + len && strchr(" \t\r\n", *end)) {
                ++end;
            }
            if (root && end != body + len) {
                cJSON_Delete(root);
                root = NULL;
            }
        }
        const cJSON *version = cJSON_GetObjectItemCaseSensitive(root, "version");
        const char *id = field(root, "request_id");
        if (!identity_uuid_valid(id)) {
            id = NULL;
        }
        if (!cJSON_IsObject(root) || !id || !cJSON_IsNumber(version) || version->valuedouble != 1) {
            status = reject(route, id, 400, "INVALID_MESSAGE", reply);
        } else if (route == API_PAIR) {
            status = pair_request(identity, root, id, body, len, now, reply);
        } else {
            status = managed_request(route, identity, host, root, id, principal, now, reply);
        }
        cJSON *item;
        cJSON_ArrayForEach(item, root) {
            if (cJSON_IsString(item)) {
                mbedtls_platform_zeroize(item->valuestring, strlen(item->valuestring));
            }
        }
        cJSON_Delete(root);
    }
    unlock();
    return status;
}
