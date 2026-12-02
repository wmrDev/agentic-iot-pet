#pragma once

#include "identity.h"
#include "pet_state.h"

typedef enum {
    PET_EXPRESSION,
    PET_STUDY_START,
    PET_STUDY_PAUSE,
    PET_STUDY_RESUME,
    PET_STUDY_FINISH,
    PET_CONFIG_SET,
    PET_ALERT_SET,
} pet_command_kind_t;

enum {
    PET_THRESHOLD = 1 << 0,
    PET_HYSTERESIS = 1 << 1,
    PET_STUDY_DEFAULT = 1 << 2,
    PET_VOLUME = 1 << 3,
    PET_MUTED = 1 << 4,
};

typedef struct {
    double threshold;
    double hysteresis;
    uint32_t duration_ms;
    uint8_t kind;
    uint8_t fields;
    uint8_t volume_pct;
    bool muted;
    uint8_t alert_mode;
} pet_command_t;

typedef enum {
    PET_APPLIED,
    PET_PENDING,
    PET_INVALID,
    PET_WRONG_PHASE,
    PET_BUSY,
    PET_STORAGE_FAILED,
} pet_command_result_t;

typedef struct {
    char request_id[PET_UUID_SIZE];
    uint32_t id;
    uint32_t lease_epoch;
    uint16_t expires_in_ms;
    uint8_t state;
} pet_confirmation_view_t;

typedef struct {
    pet_confirmation_view_t confirmation;
    uint32_t session_id;
    uint32_t elapsed_ms;
    uint32_t target_ms;
    float sound_threshold;
    float sound_level;
    uint8_t phase;
    uint8_t alert_mode;
} pet_view_t;

esp_err_t pet_app_init(void);
void pet_app_start(void);

// Lock order is pairing, then pet. The pet loop calls pairing before locking.
void pet_app_lock(void);
void pet_app_unlock(void);
bool pet_app_confirmation_pending(int64_t now);

// These operations require the pet lock. Applying a no-touch config briefly
// releases it for NVS, while the caller still holds the pairing lock.
void pet_app_set_lease(uint32_t epoch, int64_t expires_ms, int64_t now);
pet_view_t pet_app_snapshot(int64_t now);
pet_command_result_t pet_app_apply(const pet_command_t *command, const char *request_id,
                                   bool pairing_pending, int64_t (*clock_ms)(void), int64_t now);
void pet_app_gesture(gesture_event_t event, int64_t now);
void pet_app_touch(bool pressed, bool pairing_pending, int64_t now);
