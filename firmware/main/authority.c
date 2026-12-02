#include "authority.h"

#include <inttypes.h>
#include <math.h>
#include <stdio.h>
#include <string.h>

#include "cJSON.h"
#include "credentials.h"
#include "display.h"

#define LEASE_MS 6000
#define HISTORY_SIZE 64

typedef enum {
    APPLIED,
    PENDING,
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
    WRONG_PHASE,
    CONFIRMATION_BUSY,
} result_t;

static const struct {
    const char *code;
    int status;
} s_results[] = {
    [APPLIED] = {NULL, 200},
    [PENDING] = {NULL, 202},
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
    [WRONG_PHASE] = {"WRONG_PHASE", 409},
    [CONFIRMATION_BUSY] = {"CONFIRMATION_BUSY", 409},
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
    pet_command_t command;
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
    pet_app_lock();
    pet_app_set_lease(0, 0, 0);
    pet_app_unlock();
    memset(s_clients, 0, sizeof(s_clients));
    s_owner = NULL;
    s_epoch = 0;
    s_lease_expires_ms = 0;
    s_frame = (display_frame_t){0};
}

void authority_revoke(const char *client_id, int64_t now_ms)
{
    for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
        client_t *client = &s_clients[i];
        if (strcmp(client->id, client_id) == 0) {
            if (s_owner == client) {
                pet_app_lock();
                s_owner = NULL;
                pet_app_set_lease(s_epoch, 0, now_ms);
                pet_app_unlock();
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

static bool read_expression(const cJSON *params, request_t *request)
{
    if (cJSON_GetArraySize(params) != 2) {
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
            request->command.duration_ms = duration;
            return true;
        }
    }
    return false;
}

static bool read_config(const cJSON *params, pet_command_t *command)
{
    const cJSON *item;
    cJSON_ArrayForEach(item, params) {
        const char *key = item->string;
        const double value = item->valuedouble;
        uint8_t field;
        if (strcmp(key, "muted") == 0 && cJSON_IsBool(item)) {
            field = PET_MUTED;
            command->muted = cJSON_IsTrue(item);
        } else if (!cJSON_IsNumber(item) || !isfinite(value)) {
            return false;
        } else if (strcmp(key, "sound_threshold") == 0 && value > 0 && value <= 1) {
            field = PET_THRESHOLD;
            command->threshold = value;
        } else if (strcmp(key, "sound_hysteresis") == 0 && !signbit(value) && value < 1) {
            field = PET_HYSTERESIS;
            command->hysteresis = value;
        } else if (strcmp(key, "study_default_ms") == 0 &&
                   value >= STUDY_MIN_DURATION_MS && value <= STUDY_MAX_DURATION_MS) {
            field = PET_STUDY_DEFAULT;
            command->duration_ms = item->valueint;
        } else if (strcmp(key, "volume_pct") == 0 && value >= 0 && value <= 100) {
            field = PET_VOLUME;
            command->volume_pct = item->valueint;
        } else {
            return false;
        }
        if (command->fields & field) {
            return false;
        }
        command->fields |= field;
    }
    return command->fields != 0;
}

static bool read_command(const cJSON *root, request_t *request)
{
    static const char *const names[] = {
        [PET_EXPRESSION] = "expression.set",
        [PET_STUDY_START] = "study.start",
        [PET_STUDY_PAUSE] = "study.pause",
        [PET_STUDY_RESUME] = "study.resume",
        [PET_STUDY_FINISH] = "study.finish",
        [PET_CONFIG_SET] = "config.set",
        [PET_ALERT_SET] = "alert.set",
    };
    const char *action = string(root, "action");
    if (!action) {
        return false;
    }
    size_t i = 0;
    while (i < sizeof(names) / sizeof(names[0]) && strcmp(action, names[i]) != 0) {
        ++i;
    }
    if (i == sizeof(names) / sizeof(names[0])) {
        return false;
    }
    pet_command_t *command = &request->command;
    command->kind = i;
    const cJSON *params = cJSON_GetObjectItemCaseSensitive(root, "params");
    if (!cJSON_IsObject(params)) {
        return false;
    }
    const int count = cJSON_GetArraySize(params);
    switch (command->kind) {
    case PET_EXPRESSION:
        return read_expression(params, request);
    case PET_STUDY_START: {
        const int32_t duration = integer(params, "duration_ms");
        if (count != 1 || duration < (int32_t)STUDY_MIN_DURATION_MS ||
            duration > (int32_t)STUDY_MAX_DURATION_MS) {
            return false;
        }
        command->duration_ms = duration;
        return true;
    }
    case PET_CONFIG_SET:
        return read_config(params, command);
    case PET_ALERT_SET: {
        const char *mode = string(params, "mode");
        if (count != 1 || !mode) {
            return false;
        }
        if (strcmp(mode, "manual") == 0) {
            command->alert_mode = ALERT_MODE_MANUAL;
            return true;
        }
        return strcmp(mode, "auto") == 0;
    }
    default:
        return count == 0;
    }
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
        (route != API_COMMANDS || read_command(root, request))) {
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
        .pet = pet_app_snapshot(now),
    };
}

authority_snapshot_t authority_snapshot(int64_t now_ms, char owner[PET_UUID_SIZE])
{
    pet_app_lock();
    const authority_snapshot_t snapshot = snapshot_at(now_ms);
    pet_app_unlock();
    strcpy(owner, snapshot.remaining_ms ? s_owner->id : "");
    return snapshot;
}

static void format_confirmation(char *body, size_t size, const pet_confirmation_view_t *c,
                                bool include_state)
{
    static const char *const names[] = {
        [CONFIRMATION_PENDING] = "pending",
        [CONFIRMATION_APPLIED] = "applied",
        [CONFIRMATION_CANCELLED] = "cancelled",
    };
    if (!c || c->state == CONFIRMATION_NONE) {
        snprintf(body, size, "null");
        return;
    }
    snprintf(body, size, "{\"id\":%" PRIu32 ",\"request_id\":\"%s\",\"lease_epoch\":%" PRIu32
             "%s%s%s,\"expires_in_ms\":%u}",
             c->id, c->request_id, c->lease_epoch,
             include_state ? ",\"state\":\"" : "", include_state ? names[c->state] : "",
             include_state ? "\"" : "", (unsigned)c->expires_in_ms);
}

void authority_format_state(char *body, size_t size, const char *boot, const char *owner,
                            authority_snapshot_t state)
{
    static const char *const phases[] = {
        [STUDY_IDLE] = "idle", [STUDY_RUNNING] = "running", [STUDY_PAUSED] = "paused",
        [STUDY_FINISHED] = "finished", [STUDY_INTERRUPTED] = "interrupted",
    };
    char owner_json[PET_UUID_SIZE + 2] = "null";
    if (state.remaining_ms) {
        snprintf(owner_json, sizeof(owner_json), "\"%s\"", owner);
    }
    const pet_view_t *pet = &state.pet;
    char confirmation[160];
    format_confirmation(confirmation, sizeof(confirmation), &pet->confirmation, true);
    snprintf(body, size,
             "{\"version\":1,\"boot_id\":\"%s\",\"expression\":\"%s\","
             "\"owner_client_id\":%s,\"lease_epoch\":%" PRId32 ",\"lease_remaining_ms\":%u,"
             "\"uptime_ms\":%" PRId64 ",\"study\":{\"session_id\":%" PRIu32 ",\"phase\":\"%s\","
             "\"elapsed_ms\":%" PRIu32 ",\"target_ms\":%" PRIu32 "},\"alert_mode\":\"%s\","
             "\"sound_threshold\":%.9g,\"sound_level\":%.9g,\"confirmation\":%s}",
             boot, s_expressions[state.expression], owner_json, state.epoch,
             (unsigned)state.remaining_ms, state.uptime_ms, pet->session_id, phases[pet->phase],
             pet->elapsed_ms, pet->target_ms, pet->alert_mode == ALERT_MODE_MANUAL ? "manual" : "auto",
             (double)pet->sound_threshold, (double)pet->sound_level, confirmation);
}

static int reject(char *reply, const request_t *request, result_t result)
{
    const char *id = request->id;
    const char *quote = id[0] ? "\"" : "";
    snprintf(reply, API_REPLY_SIZE,
             "{\"version\":1,\"request_id\":%s%s%s,\"status\":\"rejected\","
             "\"state\":null,\"code\":\"%s\"%s}",
             quote, id[0] ? id : "null", quote, s_results[result].code,
             request->command.kind != PET_EXPRESSION ? ",\"confirmation\":null" : "");
    return s_results[result].status;
}

static int reply_json(char *reply, const char *boot, const char *principal, const cached_reply_t *entry)
{
    if (entry->result != APPLIED && entry->result != PENDING) {
        return reject(reply, &entry->request, entry->result);
    }
    // Every applied operation with a remaining lease has the requester as owner.
    char state[API_STATE_BODY_SIZE];
    authority_format_state(state, sizeof(state), boot, principal, entry->snapshot);
    const bool extended = entry->request.command.kind != PET_EXPRESSION;
    const bool pending = entry->result == PENDING;
    char confirmation[160];
    format_confirmation(confirmation, sizeof(confirmation),
                        pending ? &entry->snapshot.pet.confirmation : NULL, false);
    snprintf(reply, API_REPLY_SIZE,
             "{\"version\":1,\"request_id\":\"%s\",\"status\":\"%s\",\"state\":%s,\"code\":null%s%s}",
             entry->request.id, pending ? "pending_confirmation" : "applied", state,
             extended ? ",\"confirmation\":" : "", extended ? confirmation : "");
    return s_results[entry->result].status;
}

static result_t retry(const request_t *request, const cached_reply_t *entry, int64_t now)
{
    const request_t *old = &entry->request;
    const pet_command_t *a = &old->command;
    const pet_command_t *b = &request->command;
    if (old->route != request->route || old->sequence != request->sequence ||
        old->epoch != request->epoch || old->expression != request->expression ||
        a->kind != b->kind || a->duration_ms != b->duration_ms || a->fields != b->fields ||
        a->threshold != b->threshold || a->hysteresis != b->hysteresis ||
        a->volume_pct != b->volume_pct || a->muted != b->muted || a->alert_mode != b->alert_mode) {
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

static result_t apply(const request_t *request, client_t *client, bool pairing_pending,
                      int64_t (*clock_ms)(void), int64_t now)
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
        pet_app_set_lease(s_epoch, s_lease_expires_ms, now);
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
        pet_app_set_lease(s_epoch, s_lease_expires_ms, now);
        break;
    case API_RELEASE:
        s_owner = NULL;
        pet_app_set_lease(s_epoch, 0, now);
        break;
    case API_COMMANDS: {
        if (request->command.kind != PET_EXPRESSION) {
            static const result_t results[] = {
                [PET_APPLIED] = APPLIED, [PET_PENDING] = PENDING, [PET_INVALID] = INVALID_MESSAGE,
                [PET_WRONG_PHASE] = WRONG_PHASE, [PET_BUSY] = CONFIRMATION_BUSY,
                [PET_STORAGE_FAILED] = STORAGE_FAILED,
            };
            return results[pet_app_apply(&request->command, request->id, pairing_pending, clock_ms, now)];
        }
        s_frame = (display_frame_t){request->expression, now + request->command.duration_ms};
        display_publish(s_frame);
        break;
    }
    default:
        return INVALID_MESSAGE;
    }
    return APPLIED;
}

int authority_process(api_route_t route, const char *boot_id, const char *principal,
                      bool pairing_pending, int64_t (*clock_ms)(void),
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
        return reject(reply, &request, result);
    }
    const int64_t now_ms = clock_ms();
    client_t *client = get_client(principal);
    if (!client) {
        return reject(reply, &request, STORAGE_FAILED);
    }
    for (size_t i = 0; i < HISTORY_SIZE; ++i) {
        const cached_reply_t *entry = &client->replies[i];
        if (strcmp(entry->request.id, request.id) == 0) {
            result = retry(&request, entry, now_ms);
            return result == APPLIED ? reply_json(reply, boot_id, principal, entry) :
                   reject(reply, &request, result);
        }
    }
    if (request.sequence <= client->sequence) {
        return reject(reply, &request, STALE_SEQUENCE);
    }
    pet_app_lock();
    const int64_t applied_at = clock_ms();
    result = apply(&request, client, pairing_pending, clock_ms, applied_at);
    if (result == INVALID_MESSAGE) {
        pet_app_unlock();
        return reject(reply, &request, result);
    }
    cached_reply_t *entry = &client->replies[client->next];
    *entry = (cached_reply_t){.snapshot = snapshot_at(result == PENDING ? applied_at : clock_ms()),
                              .request = request, .result = result};
    pet_app_unlock();
    client->sequence = request.sequence;
    client->next = (client->next + 1) % HISTORY_SIZE;
    return reply_json(reply, boot_id, principal, entry);
}
