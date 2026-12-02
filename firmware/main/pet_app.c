#include "pet_app.h"

#include <inttypes.h>
#include <string.h>

#include "audio.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "events.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "gestures.h"
#include "pairing.h"
#include "pet_state.h"
#include "sdkconfig.h"
#include "sensors.h"
#include "settings.h"
#include "sound_reaction.h"
#include "telemetry.h"

static const char *const TAG = "PET";

#define LOOP_MS 10
#define SAMPLE_PERIOD_MS 1000
#define PET_TASK_PRIORITY 6

static pet_state_t s_pet;
static sound_reaction_t s_sound;
static gesture_detector_t s_gestures;
static telemetry_t s_telemetry;
static pet_settings_t s_settings;
static QueueHandle_t s_session_marker_queue;
static SemaphoreHandle_t s_pet_lock;
static TaskHandle_t s_settings_writer;
static float s_sound_level;
static uint32_t s_lease_epoch;
static int64_t s_lease_expires_ms;
static char s_confirmation_request_id[PET_UUID_SIZE];
static pet_command_t s_pending_command;
static pet_settings_t s_pending_settings;
static bool s_confirmation_storing;
static uint32_t s_press_confirmation;
static uint32_t s_tap_confirmation;

static int64_t now_ms(void)
{
    return esp_timer_get_time() / 1000;
}

static void session_marker_task(void *arg)
{
    const QueueHandle_t queue = arg;
    for (;;) {
        bool active;
        if (xQueueReceive(queue, &active, portMAX_DELAY) == pdTRUE) {
            esp_err_t err = settings_set_session_marker(active);
            if (err != ESP_OK) {
                ESP_LOGW(TAG, "Retrying session marker write after %s", esp_err_to_name(err));
                // Prefer the latest request if the marker changed during the write.
                xQueueReceive(queue, &active, 0);
                err = settings_set_session_marker(active);
            }
            if (err != ESP_OK) {
                ESP_LOGE(TAG, "Could not store session marker: %s", esp_err_to_name(err));
            }
        }
    }
}

static void request_session_marker(bool active)
{
    xQueueOverwrite(s_session_marker_queue, &active);
}

void pet_app_lock(void)
{
    if (s_pet_lock) {
        xSemaphoreTake(s_pet_lock, portMAX_DELAY);
    }
}

void pet_app_unlock(void)
{
    if (s_pet_lock) {
        xSemaphoreGive(s_pet_lock);
    }
}

static void record_study_change(int64_t now)
{
    events_record(now, TELEMETRY_EVENT_STUDY_CHANGED, s_pet.study.phase);
    ESP_LOGI(TAG, "study session=%" PRIu32 " phase=%d elapsed=%" PRIu32 " ms target=%" PRIu32
                  " ms",
             s_pet.study.session_id, (int)s_pet.study.phase,
             study_elapsed_ms(&s_pet.study, now), s_pet.study.target_ms);
}

static void handle_action(pet_action_t action, int64_t now)
{
    switch (action) {
    case PET_ACTION_STUDY_STARTED:
        request_session_marker(true);
        record_study_change(now);
        audio_play(SOUND_TOUCH);
        break;
    case PET_ACTION_STUDY_FINISHED:
        request_session_marker(false);
        record_study_change(now);
        audio_play(SOUND_STUDY_DONE);
        break;
    case PET_ACTION_STUDY_PAUSED:
    case PET_ACTION_STUDY_RESUMED:
        record_study_change(now);
        audio_play(SOUND_TOUCH);
        break;
    case PET_ACTION_CONFIRM:
        events_record(now, TELEMETRY_EVENT_CONFIRMATION,
                      s_pet.confirmation.operation_id);
        audio_play(SOUND_CONFIRM);
        break;
    case PET_ACTION_VOICE_REQUEST:
        ESP_LOGI(TAG, "voice requested (no hub connected)");
        break;
    case PET_ACTION_VOICE_RELEASE:
        ESP_LOGI(TAG, "voice released");
        break;
    case PET_ACTION_NONE:
    default:
        break;
    }
}

static void cancel_control_confirmation(int64_t now, int64_t ended_at)
{
    if (s_pet.confirmation.state == CONFIRMATION_PENDING) {
        pet_on_epoch_change(&s_pet, 0, ended_at);
        events_record(now, TELEMETRY_EVENT_CONFIRMATION, s_pet.confirmation.operation_id);
    }
}

void pet_app_set_lease(uint32_t epoch, int64_t expires_ms, int64_t now)
{
    if (!expires_ms || epoch != s_lease_epoch || now >= s_lease_expires_ms) {
        const int64_t ended_at = s_lease_expires_ms && s_lease_expires_ms < now ?
                                 s_lease_expires_ms : now;
        cancel_control_confirmation(now, ended_at);
    }
    s_lease_epoch = epoch;
    s_lease_expires_ms = expires_ms;
}

static void advance_local_state(int64_t now)
{
    if (now >= s_lease_expires_ms) {
        cancel_control_confirmation(now, s_lease_expires_ms);
    }
    const bool pending = s_pet.confirmation.state == CONFIRMATION_PENDING;
    handle_action(pet_tick(&s_pet, now, gesture_waiting_tap_release_ms(&s_gestures)), now);
    if (pending && s_pet.confirmation.state == CONFIRMATION_CANCELLED) {
        events_record(now, TELEMETRY_EVENT_CONFIRMATION, s_pet.confirmation.operation_id);
    }
}

static bool confirmation_pending(void)
{
    return s_pet.confirmation.state == CONFIRMATION_PENDING || s_confirmation_storing;
}

bool pet_app_confirmation_pending(int64_t now)
{
    pet_app_lock();
    advance_local_state(now);
    const bool pending = confirmation_pending();
    pet_app_unlock();
    return pending;
}

pet_view_t pet_app_snapshot(int64_t now)
{
    advance_local_state(now);
    const confirmation_t *c = &s_pet.confirmation;
    pet_view_t view = {
        .confirmation = {
            .id = c->id,
            .lease_epoch = c->lease_epoch,
            .state = s_confirmation_storing ? CONFIRMATION_PENDING : c->state,
            .expires_in_ms = c->state == CONFIRMATION_PENDING && now < c->expires_ms ?
                             c->expires_ms - now : 0,
        },
        .session_id = s_pet.study.session_id,
        .elapsed_ms = study_elapsed_ms(&s_pet.study, now),
        .target_ms = s_pet.study.target_ms,
        .sound_threshold = s_pet_lock ? s_settings.sound_threshold : settings_defaults().sound_threshold,
        .sound_level = s_sound_level,
        .phase = s_pet.study.phase,
        .alert_mode = s_pet.alert_mode,
    };
    strcpy(view.confirmation.request_id, s_confirmation_request_id);
    return view;
}

static void apply_settings(const pet_settings_t *settings, uint8_t fields, int64_t now)
{
    s_settings = *settings;
    s_pet.default_study_ms = settings->study_default_ms;
    sound_config_t sound = s_sound.config;
    sound.threshold = settings->sound_threshold;
    sound.hysteresis = settings->sound_hysteresis;
    sound_set_config(&s_sound, &sound);
    audio_set_output(settings->volume_pct, settings->muted);
    events_record(now, TELEMETRY_EVENT_CONFIG_CHANGED, fields);
}

static void settings_writer_task(void *arg)
{
    (void)arg;
    for (;;) {
        ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
        pet_app_lock();
        const pet_settings_t settings = s_pending_settings;
        const uint8_t fields = s_pending_command.fields;
        pet_app_unlock();
        const esp_err_t err = settings_save(&settings);
        pet_app_lock();
        const int64_t now = now_ms();
        s_confirmation_storing = false;
        if (err == ESP_OK) {
            apply_settings(&settings, fields, now);
            handle_action(PET_ACTION_CONFIRM, now);
        } else {
            s_pet.confirmation.state = CONFIRMATION_CANCELLED;
            events_record(now, TELEMETRY_EVENT_CONFIRMATION, s_pet.confirmation.operation_id);
            ESP_LOGE(TAG, "Could not store confirmed settings: %s", esp_err_to_name(err));
        }
        pet_app_unlock();
    }
}

static bool resulting_settings(const pet_command_t *command, pet_settings_t *settings)
{
    *settings = s_settings;
    const uint8_t fields = command->fields;
    const double threshold = fields & PET_THRESHOLD ? command->threshold : settings->sound_threshold;
    const double hysteresis = fields & PET_HYSTERESIS ? command->hysteresis : settings->sound_hysteresis;
    settings->sound_threshold = threshold;
    settings->sound_hysteresis = hysteresis;
    if (fields & PET_STUDY_DEFAULT) {
        settings->study_default_ms = command->duration_ms;
    }
    if (fields & PET_VOLUME) {
        settings->volume_pct = command->volume_pct;
    }
    if (fields & PET_MUTED) {
        settings->muted = command->muted;
    }
    return threshold > hysteresis && settings_valid(settings);
}

pet_command_result_t pet_app_apply(const pet_command_t *command, const char *request_id,
                                   bool pairing_pending, int64_t (*clock_ms)(void), int64_t now)
{
    if (!s_pet_lock) {
        return PET_STORAGE_FAILED;
    }
    advance_local_state(now);
    pet_settings_t settings = {0};
    const bool config = command->kind == PET_CONFIG_SET;
    if (config && !resulting_settings(command, &settings)) {
        return PET_INVALID;
    }
    const bool needs_touch = command->kind == PET_ALERT_SET ||
                             (config && (command->fields & (PET_THRESHOLD | PET_HYSTERESIS)));
    if (pairing_pending && (needs_touch || config)) {
        return PET_BUSY;
    }
    if (confirmation_pending() &&
        (needs_touch || (config && s_pending_command.kind == PET_CONFIG_SET))) {
        return PET_BUSY;
    }
    if (needs_touch) {
        if (config && !s_settings_writer) {
            return PET_STORAGE_FAILED;
        }
        if (!pet_request_confirmation(&s_pet, s_pet.next_confirmation_id, s_lease_epoch, now)) {
            return PET_BUSY;
        }
        strcpy(s_confirmation_request_id, request_id);
        s_pending_command = *command;
        s_pending_settings = settings;
        return PET_PENDING;
    }
    if (config) {
        pet_app_unlock();
        const esp_err_t err = settings_save(&settings);
        pet_app_lock();
        if (err != ESP_OK) {
            ESP_LOGE(TAG, "Could not store settings: %s", esp_err_to_name(err));
            return PET_STORAGE_FAILED;
        }
        apply_settings(&settings, command->fields, clock_ms());
        return PET_APPLIED;
    }

    study_result_t result;
    pet_action_t action;
    switch (command->kind) {
    case PET_STUDY_START:
        result = study_start(&s_pet.study, command->duration_ms, now);
        action = PET_ACTION_STUDY_STARTED;
        break;
    case PET_STUDY_PAUSE:
        result = study_pause(&s_pet.study, now);
        action = PET_ACTION_STUDY_PAUSED;
        break;
    case PET_STUDY_RESUME:
        result = study_resume(&s_pet.study, now);
        action = PET_ACTION_STUDY_RESUMED;
        break;
    case PET_STUDY_FINISH:
        result = study_finish(&s_pet.study, now);
        action = PET_ACTION_STUDY_FINISHED;
        break;
    default:
        return PET_INVALID;
    }
    if (result != STUDY_OK) {
        return result == STUDY_ERR_WRONG_PHASE ? PET_WRONG_PHASE : PET_INVALID;
    }
    handle_action(action, now);
    return PET_APPLIED;
}

void pet_app_gesture(gesture_event_t event, int64_t now)
{
    if (now >= s_lease_expires_ms) {
        cancel_control_confirmation(now, s_lease_expires_ms);
    }
    if (s_confirmation_storing && event.kind != GESTURE_HOLD_END) {
        return;
    }
    const bool pending = s_pet.confirmation.state == CONFIRMATION_PENDING;
    const pet_action_t action = pet_on_gesture(&s_pet, event, s_lease_epoch, now);
    if (pending && s_pet.confirmation.state == CONFIRMATION_CANCELLED) {
        events_record(now, TELEMETRY_EVENT_CONFIRMATION, s_pet.confirmation.operation_id);
    }
    if (action == PET_ACTION_CONFIRM) {
        if (s_pending_command.kind == PET_CONFIG_SET) {
            s_confirmation_storing = true;
            xTaskNotifyGive(s_settings_writer);
            return;
        }
        if (pet_set_alert_mode(&s_pet, s_pending_command.alert_mode)) {
            events_record(now, TELEMETRY_EVENT_ALERT_CHANGED, s_pet.alert_mode);
            if (s_pet.alert_mode == ALERT_MODE_MANUAL) {
                audio_play(SOUND_ALERT);
            }
        }
    }
    handle_action(action, now);
}

void pet_app_touch(bool pressed, bool pairing_pending, int64_t now)
{
    const bool had_tap = s_gestures.tap_pending;
    if (pressed && !s_gestures.pressed) {
        s_press_confirmation = confirmation_pending() ? s_pet.confirmation.id : 0;
    }
    const gesture_event_t gesture = gesture_update(&s_gestures, pressed, now);
    if (!had_tap && s_gestures.tap_pending) {
        s_tap_confirmation = s_press_confirmation;
    }
    if (gesture.kind == GESTURE_NONE) {
        return;
    }
    events_record(now, TELEMETRY_EVENT_TOUCH, gesture.kind);
    if (gesture.kind != GESTURE_HOLD_END) {
        const bool tap = gesture.kind == GESTURE_TAP || gesture.kind == GESTURE_DOUBLE_TAP;
        const uint32_t context = tap ? s_tap_confirmation : s_press_confirmation;
        // Keep the first tap's reservation even if another request was cancelled
        // before the detector emitted it.
        if (pairing_pending ||
            (context && (s_pet.confirmation.state != CONFIRMATION_PENDING ||
                         context != s_pet.confirmation.id)) ||
            (gesture.kind == GESTURE_DOUBLE_TAP && context != s_press_confirmation)) {
            return;
        }
    }
    pet_app_gesture(gesture, now);
}

static void restore_after_boot(void)
{
    bool marker = false;
    if (settings_get_session_marker(&marker) != ESP_OK) {
        ESP_LOGE(TAG, "Could not read session marker; assuming no active session");
    }
    study_restore_after_boot(&s_pet.study, marker);
    if (marker) {
        // The duration after the power loss is unknown and is not invented.
        ESP_LOGW(TAG, "Previous session was interrupted by a reboot");
        record_study_change(now_ms());
        request_session_marker(false);
    }
}

static void load_settings(void)
{
    esp_err_t err = settings_storage_init();
    bool used_defaults = true;
    if (err == ESP_OK) {
        err = settings_load(&s_settings, &used_defaults);
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "Settings storage unavailable (%s): using defaults", esp_err_to_name(err));
        s_settings = settings_defaults();
    }
    ESP_LOGI(TAG, "settings %s: threshold=%.3f hysteresis=%.3f study=%" PRIu32
                  " ms volume=%u%% muted=%d",
             used_defaults ? "defaults" : "stored", s_settings.sound_threshold,
             s_settings.sound_hysteresis, s_settings.study_default_ms,
             (unsigned)s_settings.volume_pct, s_settings.muted);
}

esp_err_t pet_app_init(void)
{
    if (!s_pet_lock) {
        s_pet_lock = xSemaphoreCreateMutex();
        s_session_marker_queue = xQueueCreate(1, sizeof(bool));
        if (!s_pet_lock || !s_session_marker_queue ||
            xTaskCreate(session_marker_task, "pet_marker", 3072, s_session_marker_queue,
                        PET_TASK_PRIORITY - 1, NULL) != pdPASS) {
            if (s_pet_lock) {
                vSemaphoreDelete(s_pet_lock);
                s_pet_lock = NULL;
            }
            if (s_session_marker_queue) {
                vQueueDelete(s_session_marker_queue);
                s_session_marker_queue = NULL;
            }
            return ESP_ERR_NO_MEM;
        }
        if (xTaskCreate(settings_writer_task, "pet_settings", 3072, NULL,
                        PET_TASK_PRIORITY - 1, &s_settings_writer) != pdPASS) {
            ESP_LOGE(TAG, "Could not start the settings writer");
        }
    }
    load_settings();
    telemetry_init(&s_telemetry);
    events_attach(&s_telemetry);
    pet_init(&s_pet, s_settings.study_default_ms);
    s_confirmation_request_id[0] = 0;
    s_sound_level = 0.0f;
    s_press_confirmation = 0;
    s_tap_confirmation = 0;
    restore_after_boot();

    const sound_config_t sound_cfg = {
        .threshold = s_settings.sound_threshold,
        .hysteresis = s_settings.sound_hysteresis,
        .post_playback_ms = SOUND_DEFAULT_POST_PLAYBACK_MS,
    };
    sound_init(&s_sound, &sound_cfg);
#if CONFIG_PET_SOUND_CALIBRATED
    sound_set_calibrated(&s_sound, true);
#else
    ESP_LOGW(TAG, "Sound capture not calibrated: level is recorded, reactions are off");
#endif

    const gesture_windows_t windows = GESTURE_WINDOWS_PROVISIONAL;
    gesture_init(&s_gestures, windows);
    return ESP_OK;
}

static void pet_task(void *arg)
{
    (void)arg;
    sensors_init();
    if (audio_init()) {
        pet_app_lock();
        audio_set_output(s_settings.volume_pct, s_settings.muted);
        pet_app_unlock();
    }

    int64_t next_sample_ms = now_ms();
    TickType_t last_wake = xTaskGetTickCount();
    const TickType_t period = pdMS_TO_TICKS(LOOP_MS) > 0 ? pdMS_TO_TICKS(LOOP_MS) : 1;

    for (;;) {
        const bool pairing_pending = pairing_touch_pending();
        bool pressed = false;
        const bool touch_available = sensors_touch_pressed(&pressed);
        if (touch_available) {
            pressed = pairing_filter_touch(&s_gestures, pressed, pairing_pending, now_ms());
        }

        pet_app_lock();
        const int64_t now = now_ms();

        audio_event_t audio;
        while (audio_take_event(&audio)) {
            if (audio.playing) {
                sound_playback_started(&s_sound);
            } else {
                sound_playback_finished(&s_sound, audio.at_ms);
            }
        }

        if (touch_available) {
            pet_app_touch(pressed, pairing_pending, now);
        }
        advance_local_state(now);
        const bool waiting_for_touch = s_pet.confirmation.state == CONFIRMATION_PENDING;
        const bool led = pairing_pending || (waiting_for_touch ? (now / 250) % 2 == 0 :
                         s_pet.voice_requested || s_pet.alert_mode == ALERT_MODE_MANUAL);

        float level;
        if (sensors_take_sound_level(&level)) {
            s_sound_level = level;
            if (sound_update(&s_sound, level, now)) {
                events_record(now, TELEMETRY_EVENT_SOUND_REACTION,
                              (uint32_t)(level * 1000.0f));
                if (pet_sound_reaction_alerts(&s_pet)) {
                    audio_play(SOUND_ALERT);
                }
            }
        }

        if (now >= next_sample_ms) {
            telemetry_add_sample(&s_telemetry, now, s_sound_level, (uint8_t)s_pet.study.phase);
            next_sample_ms += SAMPLE_PERIOD_MS;
        }

        pet_app_unlock();
        sensors_set_led(led);
        xTaskDelayUntil(&last_wake, period);
    }
}

void pet_app_start(void)
{
    if (pet_app_init() != ESP_OK ||
        xTaskCreate(pet_task, "pet", 6144, NULL, PET_TASK_PRIORITY, NULL) != pdPASS) {
        ESP_LOGE(TAG, "Could not start the pet task");
    }
}
