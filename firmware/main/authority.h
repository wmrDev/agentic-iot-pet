#pragma once

#include "api.h"
#include "pet_app.h"

typedef struct {
    int64_t uptime_ms;
    int32_t epoch;
    uint16_t remaining_ms;
    uint8_t expression;
    pet_view_t pet;
} authority_snapshot_t;

// Call stateful operations under the pairing lock, including revocation.
void authority_reset(void);
void authority_revoke(const char *client_id, int64_t now_ms);
authority_snapshot_t authority_snapshot(int64_t now_ms, char owner[PET_UUID_SIZE]);
int authority_process(api_route_t route, const char *boot_id, const char *principal,
                      bool pairing_pending, int64_t (*clock_ms)(void),
                      const char *body, size_t len, char reply[API_REPLY_SIZE]);
void authority_format_state(char *body, size_t size, const char *boot, const char *owner,
                            authority_snapshot_t state);
