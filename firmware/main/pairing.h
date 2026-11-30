#pragma once

#include "api.h"

// A null clock uses the device monotonic clock and schedules RAM cleanup.
esp_err_t pairing_init(uint32_t (*clock_ms)(void));

// Call from task context. Report a debounced press before its release, using
// the same monotonic millisecond clock for both edges and for reservations.
bool pairing_touch_pending(void);
void pairing_note_press(uint32_t now_ms);
void pairing_confirm_touch(uint32_t now_ms);

// USB returns the offer JSON object, or an error code.
const char *pairing_usb_offer(const device_identity_t *identity, const char *host,
                              const char *request_id, const char *kind, char reply[API_REPLY_SIZE]);

int pairing_process(api_route_t route, const device_identity_t *identity, const char *host,
                    const char *bearer, const char *body, size_t len, char reply[API_REPLY_SIZE]);
