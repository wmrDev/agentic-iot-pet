#include <stdio.h>
#include <string.h>

#include "api.h"
#include "cJSON.h"
#include "credentials.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "gestures.h"
#include "nvs.h"
#include "nvs_flash.h"
#include "pairing.h"
#include "unity.h"

#define DEVICE "00000000-0000-4000-8000-0000000000d1"
#define BOOT "00000000-0000-4000-8000-0000000000b1"
#define OTHER "00000000-0000-4000-8000-0000000000d2"
#define REQUEST "00000000-0000-4000-8000-0000000000a"
#define HOST "192.168.1.2"
#define JSON "application/json"

static const device_identity_t identity = {
    .device_id = DEVICE, .boot_id = BOOT,
    .fingerprint = "0000000000000000000000000000000000000000000000000000000000000001",
};
static uint32_t now;
static char response[API_REPLY_SIZE];
static char body[256];

static uint32_t clock_ms(void)
{
    return now;
}

static void clean_registry(void)
{
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_erase_partition(PET_SECURE_NVS));
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_init_partition(PET_SECURE_NVS));
    now = 100;
    TEST_ASSERT_EQUAL(ESP_OK, pairing_init(clock_ms));
}

static void token(char out[CREDENTIAL_LENGTH + 1], char marker)
{
    memset(out, 'A', CREDENTIAL_LENGTH);
    out[0] = marker;
    out[CREDENTIAL_LENGTH] = 0;
}

static void pair_body(const char *secret, const char *device, char request)
{
    snprintf(body, sizeof(body),
             "{\"version\":1,\"request_id\":\"" REQUEST "%c\",\"device_id\":\"%s\","
             "\"secret\":\"%s\",\"client_name\":\"Lab Client\"}", request, device, secret);
}

static int request(api_route_t route, const char *auth, const char *media, const char *data, size_t len)
{
    return api_process(route, &identity, HOST, auth, media, data, len, response);
}

static void expect(api_route_t route, const char *auth, int status, const char *code)
{
    TEST_ASSERT_EQUAL_INT(status, request(route, auth, JSON, body, strlen(body)));
    if (code) {
        TEST_ASSERT_TRUE(strstr(response, code) != NULL);
    }
}

static void extract(const char *object, const char *key, char *out, size_t capacity)
{
    cJSON *root = cJSON_Parse(response);
    TEST_ASSERT_NOT_NULL(root);
    const cJSON *parent = object ? cJSON_GetObjectItemCaseSensitive(root, object) : root;
    const char *value = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(parent, key));
    TEST_ASSERT_NOT_NULL(value);
    TEST_ASSERT_TRUE(strlen(value) < capacity);
    strcpy(out, value);
    cJSON_Delete(root);
}

static void first_secret(char secret[CREDENTIAL_LENGTH + 1])
{
    TEST_ASSERT_NULL(pairing_usb_offer(&identity, HOST, REQUEST "0", "android", response));
    extract(NULL, "secret", secret, CREDENTIAL_LENGTH + 1);
}

static void reserve_first(void)
{
    char secret[CREDENTIAL_LENGTH + 1];
    first_secret(secret);
    pair_body(secret, DEVICE, '1');
    expect(API_PAIR, NULL, 202, "pending_confirmation");
}

static void tap(void)
{
    pairing_note_press(++now);
    pairing_confirm_touch(++now);
}

static void test_offer_expires_at_sixty_seconds(void)
{
    clean_registry();
    char secret[CREDENTIAL_LENGTH + 1];
    first_secret(secret);
    pair_body(secret, DEVICE, '1');
    now += 60000;
    expect(API_PAIR, NULL, 409, "OFFER_EXPIRED");
    expect(API_PAIR, NULL, 401, "UNAUTHENTICATED");
}

static void test_touch_and_reuse(void)
{
    clean_registry();
    char secret[CREDENTIAL_LENGTH + 1];
    first_secret(secret);
    pairing_note_press(now);
    pair_body(secret, DEVICE, '1');
    expect(API_PAIR, NULL, 202, "pending_confirmation");
    TEST_ASSERT_TRUE(pairing_touch_pending());
    pairing_confirm_touch(++now);
    expect(API_PAIR, NULL, 202, "pending_confirmation");
    tap();
    TEST_ASSERT_FALSE(pairing_touch_pending());
    expect(API_PAIR, NULL, 200, "applied");
    char credential[CREDENTIAL_LENGTH + 1];
    extract("pairing", "credential", credential, sizeof(credential));
    TEST_ASSERT_TRUE(credentials_authenticate(credential));
    TEST_ASSERT_FALSE(credentials_authenticate(secret));
    pair_body(secret, DEVICE, '2');
    expect(API_PAIR, NULL, 409, "OFFER_CONSUMED");
    size_t count = 0;
    TEST_ASSERT_EQUAL(ESP_OK, credentials_count(&count));
    TEST_ASSERT_EQUAL_UINT32(1, count);
}

static void test_touch_times_out_at_boundary(void)
{
    clean_registry();
    now = UINT32_MAX - 100;
    reserve_first();
    pairing_note_press(++now);
    now += 14999;
    pairing_confirm_touch(now);
    expect(API_PAIR, NULL, 409, "CONFIRMATION_EXPIRED");
    TEST_ASSERT_FALSE(pairing_touch_pending());
    size_t count = 1;
    TEST_ASSERT_EQUAL(ESP_OK, credentials_count(&count));
    TEST_ASSERT_EQUAL_UINT32(0, count);
    now += 30000;
    expect(API_PAIR, NULL, 409, "OFFER_CONSUMED");
}

static gesture_kind_t touch_sample(gesture_detector_t *gestures, bool pressed, uint32_t at)
{
    now = at;
    const bool level = pairing_filter_touch(gestures, pressed, pairing_touch_pending(), now);
    return gesture_update(gestures, level, now).kind;
}

static void test_physical_touch_confirms_only_a_short_new_press(void)
{
    clean_registry();
    gesture_detector_t gestures;
    TEST_ASSERT_TRUE(gesture_init(&gestures, (gesture_windows_t)GESTURE_WINDOWS_PROVISIONAL));
    touch_sample(&gestures, true, now);
    reserve_first();
    touch_sample(&gestures, false, now + 20);
    expect(API_PAIR, NULL, 202, "pending_confirmation");
    touch_sample(&gestures, false, now + 400);

    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, true, now + 10));
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, true, now + 800));
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, false, now + 10));
    expect(API_PAIR, NULL, 202, "pending_confirmation");

    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, true, now + 10));
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, false, now + 50));
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, false, now + 400));
    expect(API_PAIR, NULL, 200, "applied");
}

static void test_expired_physical_confirmation_does_not_become_local_tap(void)
{
    clean_registry();
    gesture_detector_t gestures;
    TEST_ASSERT_TRUE(gesture_init(&gestures, (gesture_windows_t)GESTURE_WINDOWS_PROVISIONAL));
    reserve_first();
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, true, now + 14990));
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, false, now + 10));
    expect(API_PAIR, NULL, 409, "CONFIRMATION_EXPIRED");
    TEST_ASSERT_EQUAL(GESTURE_NONE, touch_sample(&gestures, false, now + 400));

    touch_sample(&gestures, true, now + 10);
    touch_sample(&gestures, false, now + 50);
    TEST_ASSERT_EQUAL(GESTURE_TAP, touch_sample(&gestures, false, now + 400));
}

static void test_exact_retry_retained_from_touch(void)
{
    clean_registry();
    reserve_first();
    tap();
    now += 5000;
    expect(API_PAIR, NULL, 200, NULL);
    char original[API_REPLY_SIZE];
    strcpy(original, response);
    now += 24999;
    expect(API_PAIR, NULL, 200, NULL);
    TEST_ASSERT_TRUE(strcmp(original, response) == 0);
    now++;
    expect(API_PAIR, NULL, 409, "OFFER_CONSUMED");
}

static void bearer(char auth[51], char marker)
{
    memcpy(auth, "Bearer ", 7);
    token(auth + 7, marker);
}

static void managed_body(char request_id, const char *client_id, int seq,
                         const char *field, const char *value)
{
    snprintf(body, sizeof(body),
             "{\"version\":1,\"request_id\":\"" REQUEST "%c\",\"client_id\":\"%s\","
             "\"boot_id\":\"" BOOT "\",\"sequence\":%d,\"%s\":\"%s\"}",
             request_id, client_id, seq, field, value);
}

static void test_registry_limit_and_authentication(void)
{
    clean_registry();
    char secret[CREDENTIAL_LENGTH + 1], id[PET_UUID_SIZE];
    for (unsigned i = 0; i < 5; ++i) {
        token(secret, 'B' + i);
        snprintf(id, sizeof(id), REQUEST "%u", i);
        TEST_ASSERT_FALSE(credentials_authenticate(secret));
        TEST_ASSERT_EQUAL(i < 4 ? ESP_OK : ESP_ERR_NO_MEM,
                          credentials_register(id, "android", "Lab", secret));
        TEST_ASSERT_EQUAL(i < 4, credentials_authenticate(secret));
    }
    token(secret, 'B');
    TEST_ASSERT_TRUE(credentials_authenticate(secret));
    char auth[51];
    bearer(auth, 'B');
    managed_body('5', REQUEST "0", 1, "client_kind", "android");
    expect(API_OFFERS, auth, 409, "CLIENT_LIMIT_REACHED");
}

static void test_revocation_requires_touch_only_for_other_clients(void)
{
    clean_registry();
    char a[51], b[51], c[51];
    bearer(a, 'B');
    bearer(b, 'C');
    bearer(c, 'D');
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(REQUEST "1", "android", "A", a + 7));
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(REQUEST "2", "windows", "B", b + 7));
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(REQUEST "3", "android", "C", c + 7));

    managed_body('a', REQUEST "1", 1, "target_client_id", REQUEST "2");
    expect(API_REVOKE, a, 202, "pending_confirmation");
    TEST_ASSERT_TRUE(credentials_authenticate(b + 7));
    now += 15000;
    expect(API_REVOKE, a, 409, "CONFIRMATION_EXPIRED");
    TEST_ASSERT_TRUE(credentials_authenticate(b + 7));
    managed_body('b', REQUEST "1", 2, "target_client_id", REQUEST "2");
    expect(API_REVOKE, a, 202, "pending_confirmation");
    tap();
    expect(API_REVOKE, a, 200, "applied");
    TEST_ASSERT_FALSE(credentials_authenticate(b + 7));

    managed_body('c', REQUEST "3", 1, "target_client_id", REQUEST "3");
    expect(API_REVOKE, c, 200, "applied");
    TEST_ASSERT_FALSE(pairing_touch_pending());
    expect(API_REVOKE, c, 401, "UNAUTHENTICATED");

    TEST_ASSERT_EQUAL_INT(200, request(API_CLIENTS, a, NULL, "", 0));
    TEST_ASSERT_NOT_NULL(strstr(response, "\"self\":true"));
    TEST_ASSERT_NULL(strstr(response, REQUEST "2"));
    TEST_ASSERT_NULL(strstr(response, REQUEST "3"));
}

static void test_offer_issuance_retries_do_not_extend_or_replace(void)
{
    clean_registry();
    char auth[51], secret[CREDENTIAL_LENGTH + 1], repeated[CREDENTIAL_LENGTH + 1];
    bearer(auth, 'B');
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(REQUEST "1", "android", "A", auth + 7));
    TEST_ASSERT_EQUAL_STRING("ALREADY_PAIRED",
        pairing_usb_offer(&identity, NULL, REQUEST "0", "android", response));
    managed_body('a', REQUEST "1", 1, "client_kind", "windows");
    expect(API_OFFERS, auth, 200, "\"expires_in_ms\":60000");
    extract("offer", "secret", secret, sizeof(secret));
    now += 1;
    expect(API_OFFERS, auth, 200, "\"expires_in_ms\":59999");
    extract("offer", "secret", repeated, sizeof(repeated));
    TEST_ASSERT_TRUE(strcmp(secret, repeated) == 0);
    managed_body('a', REQUEST "1", 1, "client_kind", "android");
    expect(API_OFFERS, auth, 409, "ID_CONFLICT");
    managed_body('b', REQUEST "1", 2, "client_kind", "android");
    expect(API_OFFERS, auth, 200, NULL);
    managed_body('a', REQUEST "1", 1, "client_kind", "windows");
    expect(API_OFFERS, auth, 409, "OFFER_CONSUMED");
    pair_body(secret, DEVICE, '2');
    expect(API_PAIR, NULL, 401, "UNAUTHENTICATED");
}

static void test_uniform_401_and_pair_validation_order(void)
{
    clean_registry();
    char known[CREDENTIAL_LENGTH + 1], unknown[CREDENTIAL_LENGTH + 1];
    first_secret(known);
    token(unknown, 'B');
    pair_body(unknown, DEVICE, '1');
    expect(API_PAIR, NULL, 401, NULL);
    const char rejection[] =
        "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",\"state\":null,"
        "\"code\":\"UNAUTHENTICATED\"}";
    TEST_ASSERT_EQUAL_STRING(rejection, response);
    TEST_ASSERT_EQUAL_INT(401, request(API_UNKNOWN, NULL, NULL, "", 0));
    TEST_ASSERT_EQUAL_STRING(rejection, response);
    TEST_ASSERT_EQUAL_INT(401, request(API_WRONG_METHOD, "Bearer ", NULL, "", 0));
    TEST_ASSERT_EQUAL_STRING(rejection, response);

    pair_body(unknown, OTHER, '1');
    expect(API_PAIR, NULL, 409, "DEVICE_MISMATCH");
    pair_body(known, DEVICE, '1');
    expect(API_PAIR, "", 400, "INVALID_MESSAGE");
    TEST_ASSERT_EQUAL_INT(415, request(API_PAIR, "", "text/plain", body, 1025));
    TEST_ASSERT_NOT_NULL(strstr(response, "UNSUPPORTED_MEDIA_TYPE"));
    TEST_ASSERT_EQUAL_INT(413, request(API_PAIR, "", JSON, body, 1025));
    TEST_ASSERT_NOT_NULL(strstr(response, "MESSAGE_TOO_LARGE"));
    TEST_ASSERT_EQUAL_INT(415, request(API_PAIR, NULL, JSON, "\xc0\xaf", 2));
    TEST_ASSERT_EQUAL_INT(400, request(API_PAIR, NULL, JSON, "{\"version\":01}", 14));
    expect(API_PAIR, NULL, 202, "pending_confirmation");
    pair_body(unknown, OTHER, '1');
    expect(API_PAIR, NULL, 409, "DEVICE_MISMATCH");
    pair_body(unknown, DEVICE, '1');
    expect(API_PAIR, NULL, 409, "ID_CONFLICT");
}

static void test_identity_recovers_from_missing_blob(void)
{
    clean_registry();
    nvs_handle_t nvs;
    TEST_ASSERT_EQUAL(ESP_OK, nvs_open("pet_identity", NVS_READWRITE, &nvs));
    nvs_close(nvs);
    const device_identity_t *loaded = NULL;
    TEST_ASSERT_EQUAL(ESP_OK, identity_load(&loaded));
    TEST_ASSERT_NOT_NULL(loaded);
    char previous_id[PET_UUID_SIZE];
    char credential[CREDENTIAL_LENGTH + 1];
    strcpy(previous_id, loaded->device_id);
    token(credential, 'B');
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(REQUEST "1", "android", "A", credential));

    TEST_ASSERT_EQUAL(ESP_OK, identity_load(&loaded));
    TEST_ASSERT_EQUAL_STRING(previous_id, loaded->device_id);
    TEST_ASSERT_TRUE(credentials_authenticate(credential));

    TEST_ASSERT_EQUAL(ESP_OK, nvs_open("pet_identity", NVS_READWRITE, &nvs));
    TEST_ASSERT_EQUAL(ESP_OK, nvs_erase_key(nvs, "identity"));
    TEST_ASSERT_EQUAL(ESP_OK, nvs_commit(nvs));
    nvs_close(nvs);

    TEST_ASSERT_EQUAL(ESP_OK, identity_load(&loaded));
    TEST_ASSERT_NOT_NULL(loaded);
    TEST_ASSERT_TRUE(identity_uuid_valid(loaded->device_id));
    TEST_ASSERT_TRUE(strcmp(previous_id, loaded->device_id) != 0);
    TEST_ASSERT_FALSE(credentials_authenticate(credential));
    size_t count = 1;
    TEST_ASSERT_EQUAL(ESP_OK, credentials_count(&count));
    TEST_ASSERT_EQUAL_UINT32(0, count);
    TEST_ASSERT_NULL(pairing_usb_offer(loaded, HOST, REQUEST "0", "android", response));
}

void run_identity_https_tests(void);
void run_control_tests(void);
void run_events_tests(void);

static void run_pairing_tests(void *arg)
{
    (void)arg;
    UNITY_BEGIN();
    RUN_TEST(test_offer_expires_at_sixty_seconds);
    RUN_TEST(test_touch_and_reuse);
    RUN_TEST(test_touch_times_out_at_boundary);
    RUN_TEST(test_physical_touch_confirms_only_a_short_new_press);
    RUN_TEST(test_expired_physical_confirmation_does_not_become_local_tap);
    RUN_TEST(test_exact_retry_retained_from_touch);
    RUN_TEST(test_registry_limit_and_authentication);
    RUN_TEST(test_revocation_requires_touch_only_for_other_clients);
    RUN_TEST(test_offer_issuance_retries_do_not_extend_or_replace);
    RUN_TEST(test_uniform_401_and_pair_validation_order);
    RUN_TEST(test_identity_recovers_from_missing_blob);
    UNITY_END();
    run_control_tests();
    run_events_tests();
    vTaskDelete(NULL);
}

void __wrap_app_main(void)
{
    run_identity_https_tests();
    TEST_ASSERT_EQUAL(pdPASS, xTaskCreate(run_pairing_tests, "pairing_tests", 8192, NULL, 5, NULL));
}
