#pragma once

#include "identity.h"

#define PET_HTTPS_PORT 443
#define API_STATE_BODY_SIZE 640

esp_err_t api_start(const device_identity_t *identity);
bool api_flat_json(const char *bytes, size_t len);
bool api_json_objects(const char *body, size_t len, unsigned max_depth);
bool api_utf8_valid(const char *bytes, size_t len);
const char *api_state_reply(bool authenticated, const char *boot_id, int64_t uptime_ms,
                            char body[API_STATE_BODY_SIZE]);

#define API_REQUEST_LIMIT 1024
#define API_REPLY_SIZE 1024

typedef enum {
    API_UNKNOWN,
    API_WRONG_METHOD,
    API_STATE,
    API_PAIR,
    API_OFFERS,
    API_CLIENTS,
    API_REVOKE,
    API_ACQUIRE,
    API_RENEW,
    API_RELEASE,
    API_COMMANDS,
} api_route_t;

static inline bool api_authority_route(api_route_t route)
{
    return route == API_STATE || (route >= API_ACQUIRE && route <= API_COMMANDS);
}

int api_process(api_route_t route, const device_identity_t *identity, const char *host,
                const char *authorization, const char *media, const char *body, size_t len,
                char reply[API_REPLY_SIZE]);
