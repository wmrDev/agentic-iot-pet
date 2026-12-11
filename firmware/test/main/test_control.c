#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "api.h"
#include "audio.h"
#include "credentials.h"
#include "display.h"
#include "events.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "pairing.h"
#include "pet_app.h"
#include "sensors.h"
#include "settings.h"
#include "study_session.h"
#include "unity.h"

#define CLIENT_A "11111111-1111-4111-8111-111111111111"
#define CLIENT_B "22222222-2222-4222-8222-222222222222"
#define BOOT "33333333-3333-4333-8333-333333333333"
#define OLD_BOOT "44444444-4444-4444-8444-444444444444"
#define REQUEST "55555555-5555-4555-8555-55555555"
#define JSON "application/json"
#define UNAUTHENTICATED_REPLY \
    "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",\"state\":null," \
    "\"code\":\"UNAUTHENTICATED\"}"

static const device_identity_t identity = {.boot_id = BOOT};
static uint32_t now;
static char auth_a[7 + CREDENTIAL_LENGTH + 1];
static char auth_b[sizeof(auth_a)];
static char reply[API_REPLY_SIZE];
static char body[API_REQUEST_LIMIT + 1];

// Control tests drive the real pet logic without GPIO or I2S.
bool audio_init(void) { return false; }
void audio_set_output(uint8_t volume, bool muted) { (void)volume; (void)muted; }
bool audio_play(sound_id_t sound) { (void)sound; return false; }
bool audio_take_event(audio_event_t *event) { (void)event; return false; }
sensors_available_t sensors_init(void) { return (sensors_available_t){0}; }
bool sensors_touch_pressed(bool *pressed) { (void)pressed; return false; }
void sensors_set_led(bool on) { (void)on; }
bool sensors_take_sound_level(float *level) { (void)level; return false; }

static uint32_t clock_ms(void)
{
    return now;
}

static void register_client(const char *id, char fill, char *auth)
{
    memcpy(auth, "Bearer ", 7);
    memset(auth + 7, 'A', CREDENTIAL_LENGTH);
    auth[7] = fill;
    auth[7 + CREDENTIAL_LENGTH] = 0;
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(id, "android", "Unity", auth + 7));
}

static void setup(void)
{
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_erase_partition(PET_SECURE_NVS));
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_init_partition(PET_SECURE_NVS));
    now = 0;
    TEST_ASSERT_EQUAL(ESP_OK, pairing_init(clock_ms));
    TEST_ASSERT_EQUAL(ESP_OK, pet_app_init());
    register_client(CLIENT_A, 'A', auth_a);
    register_client(CLIENT_B, 'B', auth_b);
}

static int send(api_route_t route, const char *auth, const char *media, size_t len)
{
    return api_process(route, &identity, NULL, auth, media, body, len, reply);
}

static void expect(api_route_t route, const char *auth, int status, const char *field)
{
    TEST_ASSERT_EQUAL_INT(status, send(route, auth, JSON, strlen(body)));
    TEST_ASSERT_NOT_NULL(strstr(reply, field));
}

static void request(unsigned id, unsigned sequence, const char *client, const char *boot,
                    const char *fields)
{
    snprintf(body, sizeof(body),
             "{\"version\":1,\"request_id\":\"" REQUEST "%04x\",\"sequence\":%u,"
             "\"client_id\":\"%s\",\"boot_id\":\"%s\"%s}", id, sequence, client, boot, fields);
}

#define EPOCH_1 ",\"lease_epoch\":1"
#define EXPRESSION EPOCH_1 ",\"action\":\"expression.set\",\"params\":"

static void command(unsigned id, unsigned sequence, const char *params)
{
    char fields[250];
    snprintf(fields, sizeof(fields), "%s%s", EXPRESSION, params);
    request(id, sequence, CLIENT_A, BOOT, fields);
}

static void acquire(void)
{
    request(1, 1, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_remaining_ms\":6000");
}

static void state(const char *field)
{
    body[0] = 0;
    expect(API_STATE, auth_a, 200, field);
}

static void test_lease_renews_once_and_expires_at_boundary(void)
{
    setup();
    acquire();
    now = 1000;
    request(2, 2, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_remaining_ms\":5000");
    request(1, 1, CLIENT_B, BOOT, "");
    expect(API_ACQUIRE, auth_b, 409, "BUSY");

    now = 2000;
    request(3, 3, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RENEW, auth_a, 200, "\"lease_remaining_ms\":6000");
    char renewed[API_REPLY_SIZE];
    strcpy(renewed, reply);
    now = 3000;
    expect(API_RENEW, auth_a, 200, "\"uptime_ms\":2000");
    TEST_ASSERT_EQUAL_STRING(renewed, reply);

    now = 7999;
    state("\"lease_remaining_ms\":1");
    now = 8000;
    state("\"owner_client_id\":null");
    request(4, 4, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RENEW, auth_a, 409, "LEASE_EXPIRED");
    request(1, 2, CLIENT_B, BOOT, "");
    expect(API_ACQUIRE, auth_b, 409, "ID_CONFLICT");
    request(2, 2, CLIENT_B, BOOT, "");
    expect(API_ACQUIRE, auth_b, 200, "\"lease_epoch\":2");
}

static void test_command_replays_original_snapshot_and_checks_context(void)
{
    setup();
    acquire();
    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":100}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
    char applied[API_REPLY_SIZE];
    strcpy(applied, reply);
    now = 100;
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
    TEST_ASSERT_EQUAL_STRING(applied, reply);
    state("\"expression\":\"idle\"");

    command(2, 2, "{\"expression\":\"alert\",\"duration_ms\":100}");
    expect(API_COMMANDS, auth_a, 409, "ID_CONFLICT");
    request(3, 3, CLIENT_A, OLD_BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 409, "STALE_BOOT");
    request(3, 3, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_b, 403, "CLIENT_MISMATCH");
    expect(API_RELEASE, auth_a, 200, "\"owner_client_id\":null");
    now = 200;
    expect(API_RELEASE, auth_a, 200, "\"uptime_ms\":100");
    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":100}");
    expect(API_COMMANDS, auth_a, 403, "NOT_OWNER");
    request(4, 4, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_epoch\":2");
    request(3, 3, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 409, "STALE_EPOCH");
    request(5, 3, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 409, "STALE_SEQUENCE");
    request(5, 5, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 409, "STALE_EPOCH");
    request(6, 5, CLIENT_A, BOOT, ",\"lease_epoch\":2");
    expect(API_RELEASE, auth_a, 409, "STALE_SEQUENCE");
}

static void test_evicted_reply_keeps_sequence_watermark(void)
{
    setup();
    acquire();
    for (unsigned i = 2; i <= 65; ++i) {
        request(i, i, CLIENT_A, BOOT, "");
        expect(API_ACQUIRE, auth_a, 200, "\"lease_epoch\":1");
    }
    request(1, 1, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 409, "STALE_SEQUENCE");
}

static void test_wire_validation_precedes_effects(void)
{
    setup();
    strcpy(body, "{");
    expect(API_STATE, NULL, 401, "\"request_id\":null");
    TEST_ASSERT_EQUAL_INT(401, send(API_COMMANDS, NULL, "text/plain", API_REQUEST_LIMIT + 1));
    TEST_ASSERT_EQUAL_STRING(UNAUTHENTICATED_REPLY, reply);
    TEST_ASSERT_EQUAL_INT(413, send(API_ACQUIRE, auth_a, JSON, API_REQUEST_LIMIT + 1));
    TEST_ASSERT_EQUAL_INT(415, send(API_ACQUIRE, auth_a, "text/plain", 1));
    memcpy(body, "\xc0\xaf", 2);
    TEST_ASSERT_EQUAL_INT(415, send(API_ACQUIRE, auth_a, JSON, 2));
    request(1, 1, CLIENT_A, BOOT, "");
    TEST_ASSERT_EQUAL_INT(200, send(API_ACQUIRE, auth_a, "application/json;charset=UTF-8", strlen(body)));

    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":99}");
    TEST_ASSERT_EQUAL_INT(400, send(API_COMMANDS, auth_a, JSON, strlen(body)));
    TEST_ASSERT_EQUAL_STRING(
        "{\"version\":1,\"request_id\":\"" REQUEST "0002\",\"status\":\"rejected\",\"state\":null,"
        "\"code\":\"INVALID_MESSAGE\"}", reply);

    static const char *invalid[] = {
        "{\"expression\":\"happy\",\"duration_ms\":5001}",
        "{\"expression\":\"happy\",\"duration_ms\":100.0}",
        "{\"expression\":\"happy\",\"duration_ms\":1e2}",
        "{\"expression\":\"happy\",\"duration_ms\":0100}",
        "{\"expression\":\"happy\",\"duration_ms\":-100}",
        "{\"expression\":\"happy\",\"duration_ms\":\"100\"}",
        "{\"expression\":\"happy\",\"duration_ms\":true}",
        "{\"expression\":\"happy\",\"duration_ms\":100,\"duration_\\u006ds\":100}",
        "{\"expression\":\"happy\\u0000\",\"duration_ms\":100}",
        "{\"expression\":\"happy\",\"duration_ms\":100,\"extra\":0}",
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); ++i) {
        command(2, 2, invalid[i]);
        expect(API_COMMANDS, auth_a, 400, "INVALID_MESSAGE");
    }
    request(2, 2147483648u, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 400, "INVALID_MESSAGE");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"request_id\":\"" REQUEST "0002\""));
    request(2, 2, CLIENT_A, BOOT, ",\"version\":1");
    expect(API_ACQUIRE, auth_a, 400, "INVALID_MESSAGE");
    request(2, 2, CLIENT_A, BOOT, ",\"lease_epoch\":0");
    expect(API_RENEW, auth_a, 400, "INVALID_MESSAGE");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"request_id\":\"" REQUEST "0002\""));
    request(2, 0, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 400, "INVALID_MESSAGE");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"request_id\":\"" REQUEST "0002\""));
    strcpy(body, "{\"request_id\":\"invalid\"}");
    expect(API_RELEASE, auth_a, 400, "INVALID_MESSAGE");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"request_id\":null"));
    state("\"expression\":\"idle\"");
    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":5000}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
    command(2, 2, "{\"duration_ms\":5000,\"expression\":\"hap\\u0070y\"}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
}

static void test_renew_and_release_return_uniform_401(void)
{
    setup();
    acquire();
    now = 1000;
    request(2, 2, CLIENT_A, BOOT, EPOCH_1);
    const api_route_t routes[] = {API_RENEW, API_RELEASE};
    char unknown[sizeof(auth_a)];
    strcpy(unknown, auth_a);
    unknown[7] = 'C';
    for (size_t i = 0; i < sizeof(routes) / sizeof(routes[0]); ++i) {
        TEST_ASSERT_EQUAL_INT(401, send(routes[i], NULL, JSON, strlen(body)));
        TEST_ASSERT_EQUAL_STRING(UNAUTHENTICATED_REPLY, reply);
        TEST_ASSERT_EQUAL_INT(401, send(routes[i], unknown, "text/plain", API_REQUEST_LIMIT + 1));
        TEST_ASSERT_EQUAL_STRING(UNAUTHENTICATED_REPLY, reply);
    }
    state("\"lease_remaining_ms\":5000");

    request(3, 3, CLIENT_A, BOOT, ",\"target_client_id\":\"" CLIENT_A "\"");
    expect(API_REVOKE, auth_a, 200, "\"lease_epoch\":1");
    request(2, 2, CLIENT_A, BOOT, EPOCH_1);
    for (size_t i = 0; i < sizeof(routes) / sizeof(routes[0]); ++i) {
        TEST_ASSERT_EQUAL_INT(401, send(routes[i], auth_a, JSON, strlen(body)));
        TEST_ASSERT_EQUAL_STRING(UNAUTHENTICATED_REPLY, reply);
    }
}

static void test_display_queue_delivers_latest_expression_to_consumer(void)
{
    setup();
    TEST_ASSERT_TRUE(display_queue_init());
    acquire();
    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":5000}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
    command(3, 3, "{\"expression\":\"thinking\",\"duration_ms\":100}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"thinking\"");
    display_frame_t frame;
    TEST_ASSERT_TRUE(display_take(&frame, 0));
    TEST_ASSERT_EQUAL(EXPRESSION_THINKING, display_expression_at(&frame, 99));
    TEST_ASSERT_EQUAL(EXPRESSION_IDLE, display_expression_at(&frame, 100));
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"thinking\"");
    TEST_ASSERT_FALSE(display_take(&frame, 0));
    display_queue_deinit();
}

static void test_idle_face_blinks_once_per_cycle_in_three_steps(void)
{
    TEST_ASSERT_EQUAL_INT(100, display_idle_openness_pct(0));
    TEST_ASSERT_EQUAL_INT(100, display_idle_openness_pct(3019));
    TEST_ASSERT_EQUAL_INT(55, display_idle_openness_pct(3020));
    TEST_ASSERT_EQUAL_INT(55, display_idle_openness_pct(3079));
    TEST_ASSERT_EQUAL_INT(10, display_idle_openness_pct(3080));
    TEST_ASSERT_EQUAL_INT(10, display_idle_openness_pct(3139));
    TEST_ASSERT_EQUAL_INT(55, display_idle_openness_pct(3140));
    TEST_ASSERT_EQUAL_INT(55, display_idle_openness_pct(3199));
    TEST_ASSERT_EQUAL_INT(100, display_idle_openness_pct(3200));
    TEST_ASSERT_EQUAL_INT(10, display_idle_openness_pct(3200 * 2 + 3100));
    TEST_ASSERT_EQUAL_INT64(3020, display_idle_openness_changes_in_ms(0));
    TEST_ASSERT_EQUAL_INT64(1, display_idle_openness_changes_in_ms(3019));
    TEST_ASSERT_EQUAL_INT64(60, display_idle_openness_changes_in_ms(3020));
    TEST_ASSERT_EQUAL_INT64(1, display_idle_openness_changes_in_ms(3199));
    TEST_ASSERT_EQUAL_INT64(3020, display_idle_openness_changes_in_ms(3200));
    // Waiting exactly the announced time always lands on a different openness.
    for (int64_t t = 0; t < 2 * DISPLAY_BLINK_PERIOD_MS; t += 7) {
        const int64_t wait = display_idle_openness_changes_in_ms(t);
        TEST_ASSERT_TRUE(wait > 0);
        TEST_ASSERT_TRUE(display_idle_openness_pct(t + wait - 1) == display_idle_openness_pct(t));
        TEST_ASSERT_TRUE(display_idle_openness_pct(t + wait) != display_idle_openness_pct(t));
    }
}

static void test_revocation_releases_owner_and_forgets_history(void)
{
    setup();
    acquire();
    request(7, 1, CLIENT_A, BOOT, ",\"target_client_id\":\"" CLIENT_A "\"");
    expect(API_REVOKE, auth_a, 200, "\"lease_epoch\":1");
    request(1, 1, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 401, "UNAUTHENTICATED");
    body[0] = 0;
    expect(API_STATE, auth_b, 200, "\"owner_client_id\":null");
    register_client(CLIENT_A, 'C', auth_a);
    request(1, 1, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_epoch\":2");
}

static void test_touch_revocation_replays_the_applied_state(void)
{
    setup();
    char auth_c[sizeof(auth_a)];
    register_client(OLD_BOOT, 'C', auth_c);
    acquire();
    command(2, 2, "{\"expression\":\"happy\",\"duration_ms\":100}");
    expect(API_COMMANDS, auth_a, 200, "\"expression\":\"happy\"");
    request(7, 1, CLIENT_B, BOOT, ",\"target_client_id\":\"" OLD_BOOT "\"");
    expect(API_REVOKE, auth_b, 202, "pending_confirmation");
    pairing_note_press(++now);
    pairing_confirm_touch(++now);
    expect(API_REVOKE, auth_b, 200, "\"expression\":\"happy\"");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"owner_client_id\":\"" CLIENT_A "\""));
    char applied[API_REPLY_SIZE];
    strcpy(applied, reply);
    now = 100;
    expect(API_REVOKE, auth_b, 200, "\"expression\":\"happy\"");
    TEST_ASSERT_EQUAL_STRING(applied, reply);
}

static void study_command(unsigned id, const char *action, const char *params)
{
    char fields[330];
    snprintf(fields, sizeof(fields), EPOCH_1 ",\"action\":\"%s\",\"params\":%s", action, params);
    request(id, id, CLIENT_A, BOOT, fields);
}

static void test_study_commands_and_event_replay(void)
{
    setup();
    // Heap, not .bss: keeps the test app within DRAM. Stays attached after the test.
    static telemetry_t *telemetry;
    if (telemetry == NULL) {
        telemetry = malloc(sizeof(*telemetry));
        TEST_ASSERT_NOT_NULL(telemetry);
    }
    telemetry_init(telemetry);
    events_attach(telemetry);
    acquire();
    study_command(2, "study.pause", "{}");
    expect(API_COMMANDS, auth_a, 409, "WRONG_PHASE");
    study_command(3, "study.start", "{\"duration_ms\":60000}");
    expect(API_COMMANDS, auth_a, 200, "\"phase\":\"running\"");
    now = 1500;
    expect(API_COMMANDS, auth_a, 200, "\"elapsed_ms\":0");
    state("\"elapsed_ms\":1500");
    study_command(4, "study.pause", "{}");
    expect(API_COMMANDS, auth_a, 200, "\"phase\":\"paused\"");
    now = 2100;
    state("\"elapsed_ms\":1500");
    study_command(5, "study.resume", "{}");
    expect(API_COMMANDS, auth_a, 200, "\"phase\":\"running\"");
    now = 2500;
    study_command(6, "study.finish", "{}");
    expect(API_COMMANDS, auth_a, 200, "\"elapsed_ms\":1900");
    expect(API_COMMANDS, auth_a, 200, "\"phase\":\"finished\"");

    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, NULL, &page));
    TEST_ASSERT_EQUAL_UINT32(4, page.count);
    TEST_ASSERT_EQUAL(TELEMETRY_EVENT_STUDY_CHANGED, page.events[3].kind);
    TEST_ASSERT_EQUAL(STUDY_FINISHED, page.events[3].value);
}

static void test_settings_validate_atomically_before_effects(void)
{
    setup();
    acquire();
    const char *invalid[] = {
        "{}", "{\"sound_threshold\":0}", "{\"sound_hysteresis\":0.5,\"volume_pct\":99}",
        "{\"sound_threshold\":1e999}", "{\"volume_pct\":100.0}", "{\"volume_pct\":-0}",
        "{\"muted\":1}", "{\"muted\":false,\"mut\\u0065d\":true}", "{\"extra\":false}",
        "{\"sound_threshold\":0.}", "{\"sound_threshold\":.5}", "{\"sound_threshold\":+0.5}",
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); ++i) {
        study_command(2, "config.set", invalid[i]);
        expect(API_COMMANDS, auth_a, 400, "INVALID_MESSAGE");
    }
    study_command(2, "config.set", "{\"study_default_ms\":60000,\"volume_pct\":25,\"muted\":true}");
    expect(API_COMMANDS, auth_a, 200, "\"sound_threshold\":0.5");
    pet_settings_t stored;
    bool defaults;
    TEST_ASSERT_EQUAL(ESP_OK, settings_load(&stored, &defaults));
    TEST_ASSERT_FALSE(defaults);
    TEST_ASSERT_EQUAL_UINT32(60000, stored.study_default_ms);
    TEST_ASSERT_EQUAL(25, stored.volume_pct);
    TEST_ASSERT_TRUE(stored.muted);
}

static void test_confirmation_expiry_and_release_keep_original_settings(void)
{
    setup();
    acquire();
    study_command(2, "config.set", "{\"sound_threshold\":0.7,\"volume_pct\":99}");
    expect(API_COMMANDS, auth_a, 202, "\"status\":\"pending_confirmation\"");
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"request_id\":\"" REQUEST "0002\""));
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"expires_in_ms\":15000"));
    TEST_ASSERT_NOT_NULL(strstr(reply, "\"sound_threshold\":0.5"));
    study_command(3, "alert.set", "{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 409, "CONFIRMATION_BUSY");
    now = 6000;
    state("\"state\":\"cancelled\"");
    study_command(2, "config.set", "{\"sound_threshold\":0.7,\"volume_pct\":99}");
    expect(API_COMMANDS, auth_a, 409, "LEASE_EXPIRED");
    request(4, 4, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_epoch\":2");
    study_command(2, "config.set", "{\"sound_threshold\":0.7,\"volume_pct\":99}");
    expect(API_COMMANDS, auth_a, 409, "STALE_EPOCH");

    request(5, 5, CLIENT_A, BOOT,
            ",\"lease_epoch\":2,\"action\":\"alert.set\",\"params\":{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 202, "\"state\":\"pending\"");
    now = 6100;
    request(6, 6, CLIENT_A, BOOT, ",\"lease_epoch\":2");
    expect(API_RELEASE, auth_a, 200, "\"state\":\"cancelled\"");
    state("\"alert_mode\":\"auto\"");
    now = 6550;
    pet_app_lock();
    pet_app_gesture((gesture_event_t){.kind = GESTURE_TAP, .press_start_ms = 6050,
                   .release_ms = 6200}, now);
    pet_app_unlock();
    state("\"phase\":\"idle\"");
}

static void test_protected_config_persists_together_after_touch(void)
{
    setup();
    acquire();
    now = 100;
    study_command(2, "config.set", "{\"sound_threshold\":0.75,\"volume_pct\":99}");
    expect(API_COMMANDS, auth_a, 202, "\"sound_threshold\":0.5");
    study_command(3, "config.set", "{\"volume_pct\":10}");
    expect(API_COMMANDS, auth_a, 409, "CONFIRMATION_BUSY");
    now = 600;
    pet_app_lock();
    pet_app_gesture((gesture_event_t){.kind = GESTURE_TAP, .press_start_ms = 200,
                   .release_ms = 250}, now);
    pet_app_unlock();
    body[0] = 0;
    for (unsigned i = 0; i < 20; ++i) {
        TEST_ASSERT_EQUAL(200, send(API_STATE, auth_a, JSON, 0));
        if (strstr(reply, "\"state\":\"applied\"")) {
            break;
        }
        vTaskDelay(pdMS_TO_TICKS(20));
    }
    state("\"state\":\"applied\"");
    state("\"sound_threshold\":0.75");
    pet_settings_t stored;
    bool defaults;
    TEST_ASSERT_EQUAL(ESP_OK, settings_load(&stored, &defaults));
    TEST_ASSERT_FALSE(defaults);
    TEST_ASSERT_EQUAL_FLOAT(0.75f, stored.sound_threshold);
    TEST_ASSERT_EQUAL(99, stored.volume_pct);
}

static void test_touch_applies_only_pending_operation_and_shares_pairing_slot(void)
{
    setup();
    acquire();
    now = 100;
    study_command(2, "alert.set", "{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 202, "\"alert_mode\":\"auto\"");
    request(10, 1, CLIENT_B, BOOT, ",\"target_client_id\":\"" CLIENT_A "\"");
    expect(API_REVOKE, auth_b, 409, "CONFIRMATION_BUSY");

    now = 600;
    pet_app_lock();
    pet_app_gesture((gesture_event_t){.kind = GESTURE_TAP, .press_start_ms = 90,
                   .release_ms = 200}, now);
    pet_app_unlock();
    state("\"state\":\"pending\"");
    pet_app_lock();
    pet_app_gesture((gesture_event_t){.kind = GESTURE_TAP, .press_start_ms = 200,
                   .release_ms = 250}, now);
    pet_app_unlock();
    state("\"state\":\"applied\"");
    state("\"alert_mode\":\"manual\"");
    state("\"phase\":\"idle\"");
    study_command(2, "alert.set", "{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 202, "\"alert_mode\":\"auto\"");

    request(11, 2, CLIENT_B, BOOT, ",\"target_client_id\":\"" CLIENT_A "\"");
    expect(API_REVOKE, auth_b, 202, "pending_confirmation");
    study_command(3, "alert.set", "{\"mode\":\"auto\"}");
    expect(API_COMMANDS, auth_a, 409, "CONFIRMATION_BUSY");
}

static void sample_touch(bool pressed, uint32_t at)
{
    now = at;
    pet_app_lock();
    pet_app_touch(pressed, false, now);
    pet_app_unlock();
}

static void test_late_tap_stays_with_its_cancelled_confirmation(void)
{
    setup();
    acquire();
    now = 10;
    study_command(2, "alert.set", "{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 202, "\"state\":\"pending\"");

    sample_touch(true, 40);
    now = 50;
    request(3, 3, CLIENT_A, BOOT, EPOCH_1);
    expect(API_RELEASE, auth_a, 200, "\"state\":\"cancelled\"");
    sample_touch(false, 70);

    now = 80;
    request(4, 4, CLIENT_A, BOOT, "");
    expect(API_ACQUIRE, auth_a, 200, "\"lease_epoch\":2");
    now = 90;
    request(5, 5, CLIENT_A, BOOT,
            ",\"lease_epoch\":2,\"action\":\"alert.set\",\"params\":{\"mode\":\"manual\"}");
    expect(API_COMMANDS, auth_a, 202, "\"state\":\"pending\"");
    now = 100;
    request(6, 6, CLIENT_A, BOOT, ",\"lease_epoch\":2");
    expect(API_RELEASE, auth_a, 200, "\"state\":\"cancelled\"");
    sample_touch(false, 430);
    state("\"phase\":\"idle\"");
}

void run_control_tests(void)
{
    UNITY_BEGIN();
    RUN_TEST(test_lease_renews_once_and_expires_at_boundary);
    RUN_TEST(test_command_replays_original_snapshot_and_checks_context);
    RUN_TEST(test_evicted_reply_keeps_sequence_watermark);
    RUN_TEST(test_wire_validation_precedes_effects);
    RUN_TEST(test_renew_and_release_return_uniform_401);
    RUN_TEST(test_revocation_releases_owner_and_forgets_history);
    RUN_TEST(test_touch_revocation_replays_the_applied_state);
    RUN_TEST(test_display_queue_delivers_latest_expression_to_consumer);
    RUN_TEST(test_idle_face_blinks_once_per_cycle_in_three_steps);
    RUN_TEST(test_study_commands_and_event_replay);
    RUN_TEST(test_settings_validate_atomically_before_effects);
    RUN_TEST(test_confirmation_expiry_and_release_keep_original_settings);
    RUN_TEST(test_protected_config_persists_together_after_touch);
    RUN_TEST(test_touch_applies_only_pending_operation_and_shares_pairing_slot);
    RUN_TEST(test_late_tap_stays_with_its_cancelled_confirmation);
    UNITY_END();
}
