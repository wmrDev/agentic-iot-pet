#include <stdio.h>
#include <string.h>

#include "api.h"
#include "credentials.h"
#include "display.h"
#include "nvs_flash.h"
#include "pairing.h"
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
    UNITY_END();
}
