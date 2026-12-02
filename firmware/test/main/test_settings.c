#include <stdbool.h>

#include "audio.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "nvs.h"
#include "nvs_flash.h"
#include "sensors.h"
#include "settings.h"
#include "study_session.h"
#include "test_suites.h"
#include "unity.h"

static unsigned marker_writes;
static bool fail_next_marker_write;
static QueueHandle_t observed_markers;
static unsigned sounds_played;
static sound_id_t last_sound;
static bool fail_marker_queue;

static QueueHandle_t create_test_queue(UBaseType_t length, UBaseType_t item_size)
{
    return fail_marker_queue ? NULL : xQueueCreate(length, item_size);
}

static BaseType_t fail_marker_task_creation(TaskFunction_t entry, const char *name,
                                           configSTACK_DEPTH_TYPE stack_size, void *arg,
                                           UBaseType_t priority, TaskHandle_t *handle)
{
    (void)entry;
    (void)name;
    (void)stack_size;
    (void)arg;
    (void)priority;
    (void)handle;
    return errCOULD_NOT_ALLOCATE_REQUIRED_MEMORY;
}

static esp_err_t reject_marker_restore(bool *active)
{
    (void)active;
    TEST_FAIL_MESSAGE("Pet startup reached session restore without a marker writer");
    return ESP_FAIL;
}

static esp_err_t observe_marker_write(bool active)
{
    ++marker_writes;
    if (fail_next_marker_write) {
        fail_next_marker_write = false;
        return ESP_FAIL;
    }
    if (observed_markers != NULL) {
        xQueueSend(observed_markers, &active, 0);
    }
    return ESP_OK;
}

static bool observe_sound(sound_id_t sound)
{
    ++sounds_played;
    last_sound = sound;
    return true;
}

// Exercise the real app dispatcher with spies at the hardware boundaries.
#define pet_app_init marker_fixture_init
#define pet_app_start marker_fixture_start
#define pet_app_lock marker_fixture_lock
#define pet_app_unlock marker_fixture_unlock
#define pet_app_confirmation_pending marker_fixture_pending
#define pet_app_set_lease marker_fixture_set_lease
#define pet_app_snapshot marker_fixture_snapshot
#define pet_app_apply marker_fixture_apply
#define pet_app_gesture marker_fixture_gesture
#define pet_app_touch marker_fixture_touch
#define settings_set_session_marker observe_marker_write
#define settings_get_session_marker reject_marker_restore
#define audio_play observe_sound
#define sensors_set_led(on) ((void)(on))
#undef xQueueCreate
#define xQueueCreate(length, item_size) create_test_queue(length, item_size)
#define xTaskCreate fail_marker_task_creation
#include "../../main/pet_app.c"
#undef xTaskCreate
#undef xQueueCreate
#undef sensors_set_led
#undef audio_play
#undef settings_get_session_marker
#undef settings_set_session_marker
#undef pet_app_touch
#undef pet_app_gesture
#undef pet_app_apply
#undef pet_app_snapshot
#undef pet_app_set_lease
#undef pet_app_confirmation_pending
#undef pet_app_unlock
#undef pet_app_lock
#undef pet_app_start
#undef pet_app_init

static void test_pet_does_not_start_without_marker_queue(void)
{
    fail_marker_queue = true;
    esp_err_t result = marker_fixture_init();
    fail_marker_queue = false;
    TEST_ASSERT_EQUAL(ESP_ERR_NO_MEM, result);
    TEST_ASSERT_NULL(s_pet_lock);
}

static void test_pet_does_not_start_without_marker_task(void)
{
    fail_marker_queue = false;
    TEST_ASSERT_EQUAL(ESP_ERR_NO_MEM, marker_fixture_init());
    TEST_ASSERT_NULL(s_session_marker_queue);
    TEST_ASSERT_NULL(s_pet_lock);
}

static void test_paused_tap_finishes_with_close_effects(void)
{
    pet_init(&s_pet, STUDY_MIN_DURATION_MS);
    telemetry_init(&s_telemetry);
    events_attach(&s_telemetry); // as pet_app_start does: events are recorded through events.c
    study_start(&s_pet.study, STUDY_MIN_DURATION_MS, 0);
    study_pause(&s_pet.study, 1000);
    sounds_played = 0;
    s_session_marker_queue = create_test_queue(1, sizeof(bool));
    TEST_ASSERT_NOT_NULL(s_session_marker_queue);
    bool active = true;
    xQueueOverwrite(s_session_marker_queue, &active);

    gesture_detector_t detector;
    gesture_init(&detector, (gesture_windows_t)GESTURE_WINDOWS_PROVISIONAL);
    gesture_update(&detector, true, 2000);
    gesture_update(&detector, false, 2100);
    const gesture_event_t tap = gesture_update(&detector, false, 2460);
    handle_action(pet_on_gesture(&s_pet, tap, 1, 2460), 2460);
    handle_action(pet_tick(&s_pet, 70000, PET_NO_WAITING_TAP), 70000);
    const BaseType_t received = xQueueReceive(s_session_marker_queue, &active, 0);
    vQueueDelete(s_session_marker_queue);
    s_session_marker_queue = NULL;

    TEST_ASSERT_EQUAL(STUDY_FINISHED, s_pet.study.phase);
    TEST_ASSERT_EQUAL_UINT32(1000, study_elapsed_ms(&s_pet.study, 2460));
    TEST_ASSERT_EQUAL_UINT(1, sounds_played);
    TEST_ASSERT_EQUAL(SOUND_STUDY_DONE, last_sound);
    TEST_ASSERT_EQUAL(pdTRUE, received);
    TEST_ASSERT_FALSE(active);
    telemetry_event_t events[2];
    bool gap;
    TEST_ASSERT_EQUAL_UINT(1, telemetry_read_events(&s_telemetry, 0, events, 2, &gap));
    TEST_ASSERT_EQUAL(TELEMETRY_EVENT_STUDY_CHANGED, events[0].kind);
    TEST_ASSERT_EQUAL_UINT32(STUDY_FINISHED, events[0].value);
}

static void test_study_action_does_not_write_marker_inline(void)
{
    pet_init(&s_pet, STUDY_MIN_DURATION_MS);
    telemetry_init(&s_telemetry);
    marker_writes = 0;
    s_session_marker_queue = create_test_queue(1, sizeof(bool));
    TEST_ASSERT_NOT_NULL(s_session_marker_queue);
    const gesture_event_t tap = {.kind = GESTURE_TAP, .press_start_ms = 100, .release_ms = 200};
    handle_action(pet_on_gesture(&s_pet, tap, 1, 560), 560);
    TEST_ASSERT_EQUAL(STUDY_RUNNING, s_pet.study.phase);
    bool active = false;
    TEST_ASSERT_EQUAL(pdTRUE, xQueuePeek(s_session_marker_queue, &active, 0));
    TEST_ASSERT_TRUE(active);

    const int64_t end_ms = 560 + STUDY_MIN_DURATION_MS;
    handle_action(pet_tick(&s_pet, end_ms, PET_NO_WAITING_TAP), end_ms);
    TEST_ASSERT_EQUAL(STUDY_FINISHED, s_pet.study.phase);
    TEST_ASSERT_EQUAL_UINT(0, marker_writes);

    observed_markers = create_test_queue(1, sizeof(bool));
    TEST_ASSERT_NOT_NULL(observed_markers);
    TaskHandle_t writer;
    // The test deletes the worker before freeing its queues.
    TEST_ASSERT_EQUAL(pdPASS, xTaskCreatePinnedToCore(session_marker_task, "test_marker", 3072,
                                                      s_session_marker_queue, tskIDLE_PRIORITY + 1,
                                                      &writer, xPortGetCoreID()));
    const BaseType_t received = xQueueReceive(observed_markers, &active, pdMS_TO_TICKS(1000));
    vTaskDelete(writer);
    vQueueDelete(observed_markers);
    vQueueDelete(s_session_marker_queue);
    observed_markers = NULL;
    s_session_marker_queue = NULL;
    TEST_ASSERT_EQUAL(pdTRUE, received);
    TEST_ASSERT_FALSE(active);
    TEST_ASSERT_EQUAL_UINT(1, marker_writes);
}

static void test_marker_writer_retries_failed_write(void)
{
    marker_writes = 0;
    fail_next_marker_write = true;
    const QueueHandle_t pending = create_test_queue(1, sizeof(bool));
    observed_markers = create_test_queue(1, sizeof(bool));
    TEST_ASSERT_NOT_NULL(pending);
    TEST_ASSERT_NOT_NULL(observed_markers);
    bool active = true;
    xQueueOverwrite(pending, &active);
    TaskHandle_t writer;
    TEST_ASSERT_EQUAL(pdPASS, xTaskCreatePinnedToCore(session_marker_task, "test_marker", 3072,
                                                      pending, tskIDLE_PRIORITY + 1, &writer,
                                                      xPortGetCoreID()));
    const BaseType_t received = xQueueReceive(observed_markers, &active, pdMS_TO_TICKS(1000));
    vTaskDelete(writer);
    vQueueDelete(observed_markers);
    vQueueDelete(pending);
    observed_markers = NULL;
    TEST_ASSERT_EQUAL(pdTRUE, received);
    TEST_ASSERT_TRUE(active);
    TEST_ASSERT_EQUAL_UINT(2, marker_writes);
}

// These tests use the NVS partition of the board they run on and erase it
// first. Flash the product firmware again afterwards; its stored settings
// will be back to the defaults.

static void fresh_storage(void)
{
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_erase());
    TEST_ASSERT_EQUAL(ESP_OK, settings_storage_init());
}

static void test_settings_defaults_are_valid(void)
{
    const pet_settings_t d = settings_defaults();
    TEST_ASSERT_TRUE(settings_valid(&d));
}

static void test_settings_empty_storage_loads_defaults(void)
{
    fresh_storage();
    pet_settings_t s;
    bool used_defaults = false;
    TEST_ASSERT_EQUAL(ESP_OK, settings_load(&s, &used_defaults));
    TEST_ASSERT_TRUE(used_defaults);
    const pet_settings_t d = settings_defaults();
    TEST_ASSERT_EQUAL_FLOAT(d.sound_threshold, s.sound_threshold);
    TEST_ASSERT_EQUAL_UINT32(d.study_default_ms, s.study_default_ms);
}

static void test_settings_round_trip(void)
{
    fresh_storage();
    pet_settings_t s = settings_defaults();
    s.sound_threshold = 0.3f;
    s.study_default_ms = 45u * 60u * 1000u;
    s.volume_pct = 10;
    s.muted = true;
    TEST_ASSERT_EQUAL(ESP_OK, settings_save(&s));

    pet_settings_t loaded;
    bool used_defaults = true;
    TEST_ASSERT_EQUAL(ESP_OK, settings_load(&loaded, &used_defaults));
    TEST_ASSERT_FALSE(used_defaults);
    TEST_ASSERT_EQUAL_FLOAT(0.3f, loaded.sound_threshold);
    TEST_ASSERT_EQUAL_UINT32(45u * 60u * 1000u, loaded.study_default_ms);
    TEST_ASSERT_EQUAL_UINT8(10, loaded.volume_pct);
    TEST_ASSERT_TRUE(loaded.muted);
}

static void test_settings_invalid_save_keeps_stored_values(void)
{
    fresh_storage();
    pet_settings_t good = settings_defaults();
    good.sound_threshold = 0.4f;
    TEST_ASSERT_EQUAL(ESP_OK, settings_save(&good));

    pet_settings_t bad = good;
    bad.sound_threshold = 0.03f; // below the hysteresis
    TEST_ASSERT_EQUAL(ESP_ERR_INVALID_ARG, settings_save(&bad));
    bad = good;
    bad.study_default_ms = STUDY_MIN_DURATION_MS - 1;
    TEST_ASSERT_EQUAL(ESP_ERR_INVALID_ARG, settings_save(&bad));
    bad = good;
    bad.volume_pct = 101;
    TEST_ASSERT_EQUAL(ESP_ERR_INVALID_ARG, settings_save(&bad));

    pet_settings_t loaded;
    bool used_defaults = true;
    settings_load(&loaded, &used_defaults);
    TEST_ASSERT_FALSE(used_defaults);
    TEST_ASSERT_EQUAL_FLOAT(0.4f, loaded.sound_threshold);
}

static void test_settings_corrupt_blob_falls_back_to_defaults(void)
{
    fresh_storage();
    nvs_handle_t h;
    TEST_ASSERT_EQUAL(ESP_OK, nvs_open("pet", NVS_READWRITE, &h));
    const uint8_t junk[3] = {9, 9, 9};
    TEST_ASSERT_EQUAL(ESP_OK, nvs_set_blob(h, "settings", junk, sizeof(junk)));
    nvs_commit(h);
    nvs_close(h);

    pet_settings_t s;
    bool used_defaults = false;
    TEST_ASSERT_EQUAL(ESP_OK, settings_load(&s, &used_defaults));
    TEST_ASSERT_TRUE(used_defaults);
}

static void test_session_marker_round_trip(void)
{
    fresh_storage();
    bool active = true;
    TEST_ASSERT_EQUAL(ESP_OK, settings_get_session_marker(&active));
    TEST_ASSERT_FALSE(active);
    TEST_ASSERT_EQUAL(ESP_OK, settings_set_session_marker(true));
    TEST_ASSERT_EQUAL(ESP_OK, settings_get_session_marker(&active));
    TEST_ASSERT_TRUE(active);
    TEST_ASSERT_EQUAL(ESP_OK, settings_set_session_marker(false));
    TEST_ASSERT_EQUAL(ESP_OK, settings_get_session_marker(&active));
    TEST_ASSERT_FALSE(active);
}

void run_settings_tests(void)
{
    RUN_TEST(test_pet_does_not_start_without_marker_queue);
    RUN_TEST(test_pet_does_not_start_without_marker_task);
    RUN_TEST(test_marker_writer_retries_failed_write);
    RUN_TEST(test_paused_tap_finishes_with_close_effects);
    RUN_TEST(test_study_action_does_not_write_marker_inline);
    RUN_TEST(test_settings_defaults_are_valid);
    RUN_TEST(test_settings_empty_storage_loads_defaults);
    RUN_TEST(test_settings_round_trip);
    RUN_TEST(test_settings_invalid_save_keeps_stored_values);
    RUN_TEST(test_settings_corrupt_blob_falls_back_to_defaults);
    RUN_TEST(test_session_marker_round_trip);
}
