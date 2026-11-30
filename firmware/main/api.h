#pragma once

#include "identity.h"

#define PET_HTTPS_PORT 443
#define API_STATE_BODY_SIZE 256

esp_err_t api_start(const device_identity_t *identity);
bool api_utf8_valid(const char *bytes, size_t len);
const char *api_state_reply(bool authenticated, const char *boot_id, int64_t uptime_ms,
                            char body[API_STATE_BODY_SIZE]);
