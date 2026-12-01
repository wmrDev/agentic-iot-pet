#include "authority.h"

#include <inttypes.h>
#include <stdio.h>
#include <string.h>

#include "cJSON.h"
#include "credentials.h"
#include "display.h"

#define LEASE_MS 6000
#define HISTORY_SIZE 64

typedef enum {
    APPLIED,
    INVALID_MESSAGE,
    CLIENT_MISMATCH,
    NOT_OWNER,
    STALE_BOOT,
    STALE_EPOCH,
    STALE_SEQUENCE,
    BUSY,
    ID_CONFLICT,
    LEASE_EXPIRED,
    STORAGE_FAILED,
} result_t;

static const struct {
    const char *code;
    int status;
} s_results[] = {
    [APPLIED] = {NULL, 200},
    [INVALID_MESSAGE] = {"INVALID_MESSAGE", 400},
    [CLIENT_MISMATCH] = {"CLIENT_MISMATCH", 403},
    [NOT_OWNER] = {"NOT_OWNER", 403},
    [STALE_BOOT] = {"STALE_BOOT", 409},
    [STALE_EPOCH] = {"STALE_EPOCH", 409},
    [STALE_SEQUENCE] = {"STALE_SEQUENCE", 409},
    [BUSY] = {"BUSY", 409},
    [ID_CONFLICT] = {"ID_CONFLICT", 409},
    [LEASE_EXPIRED] = {"LEASE_EXPIRED", 409},
    [STORAGE_FAILED] = {"STORAGE_FAILED", 500},
};

static const char *const s_expressions[] = {
    [EXPRESSION_IDLE] = "idle",
    [EXPRESSION_HAPPY] = "happy",
    [EXPRESSION_THINKING] = "thinking",
    [EXPRESSION_ALERT] = "alert",
};

typedef struct {
    int32_t sequence;
    int32_t epoch;
    uint16_t duration_ms;
    uint8_t route;
    uint8_t expression;
    char id[PET_UUID_SIZE];
} request_t;

typedef struct {
    authority_snapshot_t snapshot;
    request_t request;
    result_t result;
} cached_reply_t;

typedef struct {
    char id[PET_UUID_SIZE];
    int32_t sequence;
    unsigned next;
    cached_reply_t replies[HISTORY_SIZE];
} client_t;

static client_t s_clients[CLIENT_LIMIT];
static client_t *s_owner;
static int32_t s_epoch;
static int64_t s_lease_expires_ms;
static display_frame_t s_frame;

void authority_reset(void)
{
    memset(s_clients, 0, sizeof(s_clients));
    s_owner = NULL;
    s_epoch = 0;
    s_lease_expires_ms = 0;
    s_frame = (display_frame_t){0};
}

void authority_revoke(const char *client_id)
{
    for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
        client_t *client = &s_clients[i];
        if (strcmp(client->id, client_id) == 0) {
            if (s_owner == client) {
                s_owner = NULL;
            }
            memset(client, 0, sizeof(*client));
            return;
        }
    }
}

static int32_t integer(const cJSON *object, const char *key)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(object, key);
    return cJSON_IsNumber(item) && item->valuedouble <= INT32_MAX ? item->valueint : -1;
}

static const char *string(const cJSON *object, const char *key)
{
    return cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(object, key));
}

static bool read_expression(const cJSON *root, request_t *request)
{
    const char *action = string(root, "action");
    const cJSON *params = cJSON_GetObjectItemCaseSensitive(root, "params");
    if (!action || strcmp(action, "expression.set") != 0 ||
        !cJSON_IsObject(params) || cJSON_GetArraySize(params) != 2) {
        return false;
    }
    const char *expression = string(params, "expression");
    const int32_t duration = integer(params, "duration_ms");
    if (!expression || duration < 100 || duration > 5000) {
        return false;
    }
    for (size_t i = 0; i < sizeof(s_expressions) / sizeof(s_expressions[0]); ++i) {
        if (strcmp(expression, s_expressions[i]) == 0) {
            request->expression = i;
            request->duration_ms = duration;
            return true;
        }
    }
    return false;
}

static result_t decode(api_route_t route, const char *body, size_t len, const char *principal,
                       const char *boot_id, request_t *request)
{
    if (!api_json_objects(body, len, route == API_COMMANDS ? 2 : 1)) {
        return INVALID_MESSAGE;
    }
    const char *end = NULL;
    cJSON *root = cJSON_ParseWithLengthOpts(body, len, &end, false);
    while (root && end < body + len && strchr(" \t\r\n", *end)) {
        ++end;
    }
    result_t result = INVALID_MESSAGE;
    const char *id = string(root, "request_id");
    const bool valid_id = identity_uuid_valid(id);
    if (valid_id) {
        strcpy(request->id, id);
    }
    const char *client = string(root, "client_id");
    const char *boot = string(root, "boot_id");
    request->route = route;
    request->sequence = integer(root, "sequence");
    request->epoch = route == API_ACQUIRE ? 0 : integer(root, "lease_epoch");

    // The expected field count plus typed lookups rejects both extras and duplicates.
    const int fields = route == API_COMMANDS ? 8 : route == API_ACQUIRE ? 5 : 6;
    if (cJSON_IsObject(root) && end == body + len && cJSON_GetArraySize(root) == fields &&
        integer(root, "version") == 1 && valid_id &&
        identity_uuid_valid(client) && identity_uuid_valid(boot) && request->sequence > 0 &&
        (route == API_ACQUIRE || request->epoch > 0) &&
        (route != API_COMMANDS || read_expression(root, request))) {
        result = strcmp(client, principal) != 0 ? CLIENT_MISMATCH :
                 strcmp(boot, boot_id) != 0 ? STALE_BOOT : APPLIED;
    }
    cJSON_Delete(root);
    return result;
}

static client_t *get_client(const char *id)
{
    client_t *empty = NULL;
    for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
        client_t *client = &s_clients[i];
        if (strcmp(client->id, id) == 0) {
            return client;
        }
        if (!empty && !client->id[0]) {
            empty = client;
        }
    }
    if (empty) {
        strcpy(empty->id, id);
    }
    return empty;
}

static authority_snapshot_t snapshot_at(int64_t now)
{
    return (authority_snapshot_t){
        .uptime_ms = now,
        .epoch = s_epoch,
        .remaining_ms = s_owner && now < s_lease_expires_ms ? s_lease_expires_ms - now : 0,
        .expression = display_expression_at(&s_frame, now),
    };
}

authority_snapshot_t authority_snapshot(int64_t now_ms, char owner[PET_UUID_SIZE])
{
    const authority_snapshot_t snapshot = snapshot_at(now_ms);
    strcpy(owner, snapshot.remaining_ms ? s_owner->id : "");
    return snapshot;
}

void authority_format_state(char *body, size_t size, const char *boot, const char *owner,
                            authority_snapshot_t state)
{
    char owner_json[PET_UUID_SIZE + 2] = "null";
    if (state.remaining_ms) {
        snprintf(owner_json, sizeof(owner_json), "\"%s\"", owner);
    }
    snprintf(body, size,
             "{\"version\":1,\"boot_id\":\"%s\",\"expression\":\"%s\","
             "\"owner_client_id\":%s,\"lease_epoch\":%" PRId32 ",\"lease_remaining_ms\":%u,"
             "\"uptime_ms\":%" PRId64 "}",
             boot, s_expressions[state.expression], owner_json, state.epoch,
             (unsigned)state.remaining_ms, state.uptime_ms);
}

static int reject(char *reply, const char *id, result_t result)
{
    const char *quote = id[0] ? "\"" : "";
    snprintf(reply, API_REPLY_SIZE,
             "{\"version\":1,\"request_id\":%s%s%s,\"status\":\"rejected\","
             "\"state\":null,\"code\":\"%s\"}",
             quote, id[0] ? id : "null", quote, s_results[result].code);
    return s_results[result].status;
}

static int reply_json(char *reply, const char *boot, const char *principal, const cached_reply_t *entry)
{
    if (entry->result != APPLIED) {
        return reject(reply, entry->request.id, entry->result);
    }
    // Every applied operation with a remaining lease has the requester as owner.
    char state[API_STATE_BODY_SIZE];
    authority_format_state(state, sizeof(state), boot, principal, entry->snapshot);
    snprintf(reply, API_REPLY_SIZE,
             "{\"version\":1,\"request_id\":\"%s\",\"status\":\"applied\",\"state\":%s,\"code\":null}",
             entry->request.id, state);
    return 200;
}

static result_t retry(const request_t *request, const cached_reply_t *entry, int64_t now)
{
    const request_t *old = &entry->request;
    if (old->route != request->route || old->sequence != request->sequence ||
        old->epoch != request->epoch || old->expression != request->expression ||
        old->duration_ms != request->duration_ms) {
        return ID_CONFLICT;
    }
    if (entry->snapshot.epoch != s_epoch) {
        return STALE_EPOCH;
    }
    if (request->route == API_RELEASE && entry->result == APPLIED) {
        return APPLIED;
    }
    if (!s_owner) {
        return NOT_OWNER;
    }
    return now < s_lease_expires_ms ? APPLIED : LEASE_EXPIRED;
}

static result_t apply(const request_t *request, client_t *client, int64_t now)
{
    if (request->route == API_ACQUIRE) {
        if (s_owner && now < s_lease_expires_ms) {
            return s_owner == client ? APPLIED : BUSY;
        }
        if (s_epoch == INT32_MAX) {
            return STALE_EPOCH;
        }
        s_owner = client;
        ++s_epoch;
        s_lease_expires_ms = now + LEASE_MS;
        return APPLIED;
    }

    if (request->epoch != s_epoch) {
        return STALE_EPOCH;
    }
    if (s_owner != client) {
        return NOT_OWNER;
    }
    if (now >= s_lease_expires_ms) {
        return LEASE_EXPIRED;
    }

    switch (request->route) {
    case API_RENEW:
        s_lease_expires_ms = now + LEASE_MS;
        break;
    case API_RELEASE:
        s_owner = NULL;
        break;
    case API_COMMANDS:
        s_frame = (display_frame_t){request->expression, now + request->duration_ms};
        display_publish(s_frame);
        break;
    default:
        return INVALID_MESSAGE;
    }
    return APPLIED;
}

int authority_process(api_route_t route, const char *boot_id, const char *principal,
                      int64_t (*clock_ms)(void),
                      const char *body, size_t len, char reply[API_REPLY_SIZE])
{
    if (route == API_STATE) {
        char owner[PET_UUID_SIZE];
        const authority_snapshot_t state = authority_snapshot(clock_ms(), owner);
        authority_format_state(reply, API_REPLY_SIZE, boot_id, owner, state);
        return 200;
    }
    request_t request = {0};
    result_t result = decode(route, body, len, principal, boot_id, &request);
    if (result != APPLIED) {
        return reject(reply, request.id, result);
    }
    const int64_t now_ms = clock_ms();
    client_t *client = get_client(principal);
    if (!client) {
        return reject(reply, request.id, STORAGE_FAILED);
    }
    for (size_t i = 0; i < HISTORY_SIZE; ++i) {
        const cached_reply_t *entry = &client->replies[i];
        if (strcmp(entry->request.id, request.id) == 0) {
            result = retry(&request, entry, now_ms);
            return result == APPLIED ? reply_json(reply, boot_id, principal, entry) :
                   reject(reply, request.id, result);
        }
    }
    if (request.sequence <= client->sequence) {
        return reject(reply, request.id, STALE_SEQUENCE);
    }
    result = apply(&request, client, now_ms);
    cached_reply_t *entry = &client->replies[client->next];
    *entry = (cached_reply_t){.snapshot = snapshot_at(now_ms), .request = request, .result = result};
    client->sequence = request.sequence;
    client->next = (client->next + 1) % HISTORY_SIZE;
    return reply_json(reply, boot_id, principal, entry);
}
