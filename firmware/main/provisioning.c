#include "provisioning.h"

#include <inttypes.h>
#include <stdio.h>
#include <string.h>


#include "api.h"
#include "cJSON.h"
#include "credentials.h"
#include "driver/usb_serial_jtag.h"
#include "driver/usb_serial_jtag_vfs.h"
#include "esp_log.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "mbedtls/base64.h"
#include "mbedtls/platform_util.h"
#include "mbedtls/sha256.h"
#include "net.h"

#define USB_PREFIX "@pp1 "
#define USB_PREFIX_LEN (sizeof(USB_PREFIX) - 1)
#define USB_MAX_FRAME 1024
#define OFFER_LIFETIME_US 60000000

typedef struct {
    char request_id[PET_UUID_SIZE];
    char client_kind[8];
    char secret[44];
    uint8_t hash[32];
    int64_t expires_us;
} offer_t;

static offer_t s_offer;
static esp_timer_handle_t s_offer_expiry;
static portMUX_TYPE s_offer_lock = portMUX_INITIALIZER_UNLOCKED;

// cJSON decodes strings. This pass restricts input to a flat JSON object with
// only string values and the exact integer version, and rejects hidden NULs.
static bool valid_frame_json(const char *json, size_t len)
{
    bool quoted = false;
    bool saw_object = false;
    for (size_t i = 0; i < len; ++i) {
        const unsigned char byte = json[i];
        if (quoted) {
            if (byte < 0x20) {
                return false;
            }
            if (byte == '\\') {
                if (++i == len) {
                    return false;
                }
                if (json[i] == 'u') {
                    if (len - i < 5 || memcmp(json + i + 1, "0000", 4) == 0) {
                        return false;
                    }
                    for (size_t j = 1; j <= 4; ++j) {
                        const char digit = json[i + j];
                        if (!digit || !strchr("0123456789abcdefABCDEF", digit)) {
                            return false;
                        }
                    }
                    i += 4;
                }
            } else if (byte == '"') {
                quoted = false;
            }
        } else if (byte == '"') {
            quoted = true;
        } else if (byte == '{') {
            if (saw_object) {
                return false;
            }
            saw_object = true;
        } else if (byte == '1') {
            if (i + 1 == len || !strchr(" \t\r,}", json[i + 1])) {
                return false;
            }
        } else if (!byte || !strchr(" \t\r}:,", byte)) {
            return false;
        }
    }
    return saw_object && !quoted && api_utf8_valid(json, len);
}

static bool decode_request(const cJSON *root, usb_request_t *out)
{
    const cJSON *version = cJSON_GetObjectItemCaseSensitive(root, "version");
    const char *id = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "request_id"));
    const char *op = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "op"));
    if (!cJSON_IsObject(root) || !cJSON_IsNumber(version) || version->valueint != 1 ||
        !identity_uuid_valid(id) || !op) {
        return false;
    }

    // Every required name must exist and the member count must match the schema.
    const int fields = cJSON_GetArraySize(root);
    if (strcmp(op, "hello") == 0 && fields == 3) {
        out->op = USB_HELLO;
    } else if (strcmp(op, "wifi.set") == 0 && fields == 5) {
        const char *ssid = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "ssid"));
        const char *pass = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "password"));
        if (!ssid || !pass || !net_profile_valid(ssid, pass)) {
            return false;
        }
        out->op = USB_WIFI_SET;
        strcpy(out->ssid, ssid);
        strcpy(out->password, pass);
    } else if (strcmp(op, "offer.create") == 0 && fields == 4) {
        const char *kind = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "client_kind"));
        if (!kind || (strcmp(kind, "windows") != 0 && strcmp(kind, "android") != 0)) {
            return false;
        }
        out->op = USB_OFFER_CREATE;
        strcpy(out->client_kind, kind);
    } else {
        return false;
    }
    memcpy(out->request_id, id, sizeof(out->request_id));
    return true;
}

usb_parse_result_t provisioning_parse(const char *frame, size_t len, usb_request_t *out)
{
    mbedtls_platform_zeroize(out, sizeof(*out));
    if (len > USB_MAX_FRAME) {
        return USB_PARSE_TOO_LARGE;
    }
    if (len <= USB_PREFIX_LEN || memcmp(frame, USB_PREFIX, USB_PREFIX_LEN) != 0 ||
        frame[len - 1] != '\n') {
        return USB_PARSE_INVALID;
    }
    const size_t json_len = len - USB_PREFIX_LEN - 1;
    if (!valid_frame_json(frame + USB_PREFIX_LEN, json_len)) {
        return USB_PARSE_INVALID;
    }
    char json[USB_MAX_FRAME];
    memcpy(json, frame + USB_PREFIX_LEN, json_len);
    json[json_len] = '\0';
    cJSON *root = cJSON_ParseWithLengthOpts(json, json_len + 1, NULL, true);
    mbedtls_platform_zeroize(json, json_len + 1);
    const bool valid = decode_request(root, out);
    cJSON *entry;
    cJSON_ArrayForEach(entry, root) {
        if (cJSON_IsString(entry)) {
            mbedtls_platform_zeroize(entry->valuestring, strlen(entry->valuestring));
        }
    }
    cJSON_Delete(root);
    return valid ? USB_PARSE_OK : USB_PARSE_INVALID;
}

static void send_reply(const usb_request_t *request, const char *code, const char *details)
{
    static const char *const ops[] = {"\"hello\"", "\"wifi.set\"", "\"offer.create\""};
    char id[PET_UUID_SIZE + 2] = "null";
    char error[40] = "null";
    if (request) {
        snprintf(id, sizeof(id), "\"%s\"", request->request_id);
    }
    if (code) {
        snprintf(error, sizeof(error), "\"%s\"", code);
    }
    char line[512];
    const int len = snprintf(line, sizeof(line),
                             "\n" USB_PREFIX "{\"version\":1,\"op\":%s,\"request_id\":%s,"
                             "\"status\":\"%s\",\"code\":%s%s}\n",
                             request ? ops[request->op] : "null", id,
                             code ? "rejected" : "applied", error, details);
    if (len > 0 && (size_t)len < sizeof(line) &&
        usb_serial_jtag_write_bytes(line, len, pdMS_TO_TICKS(100)) != len) {
        ESP_LOGW("PET_USB", "Could not queue the USB response");
    }
    mbedtls_platform_zeroize(line, sizeof(line));
}

static void discard_offer_secret_locked(void)
{
    mbedtls_platform_zeroize(s_offer.secret, sizeof(s_offer.secret));
    mbedtls_platform_zeroize(s_offer.hash, sizeof(s_offer.hash));
    s_offer.expires_us = 0;
}

static void expire_offer(void *arg)
{
    (void)arg;
    portENTER_CRITICAL(&s_offer_lock);
    if (esp_timer_get_time() >= s_offer.expires_us) {
        discard_offer_secret_locked();
    }
    portEXIT_CRITICAL(&s_offer_lock);
}

static bool issue_offer(const usb_request_t *request)
{
    offer_t offer = {0};
    uint8_t random[32];
    uint8_t base64[45];
    size_t len = 0;
    esp_fill_random(random, sizeof(random));
    const int result = mbedtls_base64_encode(base64, sizeof(base64), &len, random, sizeof(random));
    mbedtls_platform_zeroize(random, sizeof(random));
    if (result != 0 || len != 44) {
        mbedtls_platform_zeroize(base64, sizeof(base64));
        return false;
    }
    for (size_t i = 0; i < sizeof(offer.secret) - 1; ++i) {
        offer.secret[i] = base64[i] == '+' ? '-' : base64[i] == '/' ? '_' : (char)base64[i];
    }
    mbedtls_platform_zeroize(base64, sizeof(base64));
    if (mbedtls_sha256((const unsigned char *)offer.secret, sizeof(offer.secret) - 1,
                       offer.hash, 0) != 0) {
        mbedtls_platform_zeroize(&offer, sizeof(offer));
        return false;
    }
    strcpy(offer.request_id, request->request_id);
    strcpy(offer.client_kind, request->client_kind);
    offer.expires_us = esp_timer_get_time() + OFFER_LIFETIME_US;
    esp_timer_stop(s_offer_expiry);
    portENTER_CRITICAL(&s_offer_lock);
    s_offer = offer;
    portEXIT_CRITICAL(&s_offer_lock);
    mbedtls_platform_zeroize(&offer, sizeof(offer));
    if (esp_timer_start_once(s_offer_expiry, OFFER_LIFETIME_US) != ESP_OK) {
        portENTER_CRITICAL(&s_offer_lock);
        discard_offer_secret_locked();
        portEXIT_CRITICAL(&s_offer_lock);
        return false;
    }
    return true;
}

static const char *create_offer(const usb_request_t *request, const device_identity_t *identity,
                                int64_t provisioning_deadline_us, char *details, size_t capacity)
{
    size_t clients;
    if (credentials_count(&clients) != ESP_OK) {
        return "STORAGE_FAILED";
    }
    if (clients) {
        portENTER_CRITICAL(&s_offer_lock);
        discard_offer_secret_locked();
        portEXIT_CRITICAL(&s_offer_lock);
        return "ALREADY_PAIRED";
    }
    char host[NET_HOST_SIZE];
    if (!net_host(host)) {
        return "NETWORK_REQUIRED";
    }
    if (esp_timer_get_time() >= provisioning_deadline_us) {
        return "PROVISIONING_INACTIVE";
    }
    if (strcmp(request->request_id, s_offer.request_id) == 0) {
        if (strcmp(request->client_kind, s_offer.client_kind) != 0) {
            return "ID_CONFLICT";
        }
    } else if (!issue_offer(request)) {
        return "STORAGE_FAILED";
    }

    char secret[sizeof(s_offer.secret)];
    portENTER_CRITICAL(&s_offer_lock);
    const int64_t remaining_us = s_offer.expires_us - esp_timer_get_time();
    if (remaining_us <= 0) {
        discard_offer_secret_locked();
        portEXIT_CRITICAL(&s_offer_lock);
        return "OFFER_EXPIRED";
    }
    memcpy(secret, s_offer.secret, sizeof(secret));
    portEXIT_CRITICAL(&s_offer_lock);
    snprintf(details, capacity,
             ",\"offer\":{\"version\":1,\"device_id\":\"%s\",\"fingerprint\":\"%s\","
             "\"host\":\"%s\",\"port\":%d,\"client_kind\":\"%s\",\"secret\":\"%s\","
             "\"expires_in_ms\":%" PRIi64 "}",
             identity->device_id, identity->fingerprint, host, PET_HTTPS_PORT,
             request->client_kind, secret, (remaining_us + 999) / 1000);
    mbedtls_platform_zeroize(secret, sizeof(secret));
    return NULL;
}

static void handle_frame(const char *line, size_t len, const device_identity_t *identity,
                         int64_t deadline_us)
{
    usb_request_t request;
    const usb_parse_result_t parsed = provisioning_parse(line, len, &request);
    const char *code = NULL;
    char details[384] = "";
    if (esp_timer_get_time() >= deadline_us) {
        code = "PROVISIONING_INACTIVE";
    } else if (parsed != USB_PARSE_OK) {
        code = parsed == USB_PARSE_TOO_LARGE ? "MESSAGE_TOO_LARGE" : "INVALID_MESSAGE";
    } else if (request.op == USB_HELLO) {
        char host[NET_HOST_SIZE];
        char host_json[NET_HOST_SIZE + 2] = "null";
        if (net_host(host)) {
            snprintf(host_json, sizeof(host_json), "\"%s\"", host);
        }
        snprintf(details, sizeof(details),
                 ",\"device_id\":\"%s\",\"fingerprint\":\"%s\",\"port\":%d,\"host\":%s",
                 identity->device_id, identity->fingerprint, PET_HTTPS_PORT, host_json);
    } else if (request.op == USB_WIFI_SET) {
        char host[NET_HOST_SIZE];
        if (net_provision(request.ssid, request.password, deadline_us, host) == ESP_OK) {
            snprintf(details, sizeof(details), ",\"host\":\"%s\"", host);
        } else {
            code = "WIFI_FAILED";
        }
    } else {
        code = create_offer(&request, identity, deadline_us, details, sizeof(details));
    }
    send_reply(parsed == USB_PARSE_OK ? &request : NULL, code, details);
    mbedtls_platform_zeroize(&request, sizeof(request));
    mbedtls_platform_zeroize(details, sizeof(details));
}

esp_err_t provisioning_run(const device_identity_t *identity, int64_t deadline_us)
{
    usb_serial_jtag_driver_config_t config = {.tx_buffer_size = 1024, .rx_buffer_size = 2048};
    const esp_timer_create_args_t expiry = {.callback = expire_offer, .name = "usb_offer"};
    esp_err_t err = esp_timer_create(&expiry, &s_offer_expiry);
    if (err != ESP_OK) {
        return err;
    }
    err = usb_serial_jtag_driver_install(&config);
    if (err != ESP_OK) {
        esp_timer_delete(s_offer_expiry);
        return err;
    }
    usb_serial_jtag_vfs_use_driver();

    char frame[USB_MAX_FRAME];
    size_t len = 0;
    uint8_t bytes[64];
    for (;;) {
        const int received = usb_serial_jtag_read_bytes(bytes, sizeof(bytes), pdMS_TO_TICKS(100));
        for (int i = 0; i < received; ++i) {
            if (len < sizeof(frame)) {
                frame[len] = (char)bytes[i];
            }
            if (len <= sizeof(frame)) {
                ++len;
            }
            if (bytes[i] == '\n') {
                if (len >= USB_PREFIX_LEN && memcmp(frame, USB_PREFIX, USB_PREFIX_LEN) == 0) {
                    handle_frame(frame, len, identity, deadline_us);
                }
                mbedtls_platform_zeroize(frame, sizeof(frame));
                len = 0;
            }
        }
        mbedtls_platform_zeroize(bytes, sizeof(bytes));
    }
}
