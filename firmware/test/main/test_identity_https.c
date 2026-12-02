#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "api.h"
#include "credentials.h"
#include "nvs.h"
#include "identity.h"
#include "provisioning.h"
#include "unity.h"

#define REQUEST_ID "00000000-0000-4000-8000-0000000000d1"
#define PREFIX "@pp1 {\"version\":1,\"request_id\":\"" REQUEST_ID "\","
#define HELLO PREFIX "\"op\":\"hello\"}\n"

static void test_fingerprint_hashes_spki_bytes_as_lowercase_hex(void)
{
    // Standard SHA-256 known-answer bytes, independent of key generation.
    const uint8_t bytes[] = {0x61, 0x62, 0x63};
    char hex[65];
    TEST_ASSERT_EQUAL(ESP_OK, identity_spki_fingerprint(bytes, sizeof(bytes), hex));
    TEST_ASSERT_EQUAL_STRING(
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hex);
}

static void test_usb_decodes_the_three_operations(void)
{
    usb_request_t request;
    TEST_ASSERT_EQUAL(USB_PARSE_OK, provisioning_parse(HELLO, sizeof(HELLO) - 1, &request));
    TEST_ASSERT_EQUAL(USB_HELLO, request.op);
    TEST_ASSERT_EQUAL_STRING(REQUEST_ID, request.request_id);

    char frame[160];
    char dummy[9];
    memset(dummy, 'x', sizeof(dummy) - 1);
    dummy[sizeof(dummy) - 1] = 0;
    int len = snprintf(frame, sizeof(frame), PREFIX
                       "\"op\":\"wifi.set\",\"ssid\":\"lab\",\"password\":\"%s\"}\n", dummy);
    TEST_ASSERT_EQUAL(USB_PARSE_OK, provisioning_parse(frame, len, &request));
    TEST_ASSERT_EQUAL(USB_WIFI_SET, request.op);
    TEST_ASSERT_EQUAL_STRING("lab", request.ssid);
    TEST_ASSERT_TRUE(memcmp(dummy, request.password, sizeof(dummy)) == 0);

    const char offer[] = PREFIX "\"op\":\"offer.create\",\"client_kind\":\"windows\"}\r\n";
    TEST_ASSERT_EQUAL(USB_PARSE_OK, provisioning_parse(offer, sizeof(offer) - 1, &request));
    TEST_ASSERT_EQUAL(USB_OFFER_CREATE, request.op);
    TEST_ASSERT_EQUAL_STRING("windows", request.client_kind);
}

static void test_usb_rejects_invalid_frames(void)
{
    const char *invalid[] = {
        "@pp1 {\"version\":1.0,\"request_id\":\"" REQUEST_ID "\",\"op\":\"hello\"}\n",
        "@pp1 {\"version\":01,\"request_id\":\"" REQUEST_ID "\",\"op\":\"hello\"}\n",
        PREFIX "\"op\":\"hello\",\"o\\u0070\":\"hello\"}\n",
        PREFIX "\"op\":\"hello\",\"extra\":true}\n",
        PREFIX "\"op\":\"hello\\u0000\"}\n",
        PREFIX "\"op\":\"hello\\u00xx\"}\n",
        PREFIX "\"op\":\"hel\xC0\xAF\"}\n",
        PREFIX "\"op\":\"hello\"} {}\n",
        PREFIX "\"op\":\"hello\"}",
        PREFIX "\"op\":\"offer.create\"}\n",
        "log: " HELLO,
    };
    usb_request_t request;
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); ++i) {
        TEST_ASSERT_EQUAL(USB_PARSE_INVALID, provisioning_parse(invalid[i], strlen(invalid[i]),
                                                             &request));
    }
}

static void test_usb_enforces_the_full_line_limit(void)
{
    char frame[1025];
    memcpy(frame, HELLO, sizeof(HELLO) - 2);
    memset(frame + sizeof(HELLO) - 2, ' ', sizeof(frame) - sizeof(HELLO) + 2);
    frame[1023] = '\n';
    usb_request_t request;
    TEST_ASSERT_EQUAL(USB_PARSE_OK, provisioning_parse(frame, 1024, &request));
    frame[1023] = ' ';
    frame[1024] = '\n';
    TEST_ASSERT_EQUAL(USB_PARSE_TOO_LARGE, provisioning_parse(frame, 1025, &request));
}

static void test_state_rejects_without_revealing_private_fields(void)
{
    char body[API_STATE_BODY_SIZE];
    TEST_ASSERT_EQUAL_STRING("401 Unauthorized", api_state_reply(false, REQUEST_ID, 123, body));
    TEST_ASSERT_EQUAL_STRING(
        "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",\"state\":null,"
        "\"code\":\"UNAUTHENTICATED\"}", body);
}

static void test_state_includes_current_boot_and_uptime(void)
{
    char body[API_STATE_BODY_SIZE];
    TEST_ASSERT_EQUAL_STRING("200 OK", api_state_reply(true, REQUEST_ID, 123, body));
    TEST_ASSERT_EQUAL_STRING(
        "{\"version\":1,\"boot_id\":\"" REQUEST_ID "\",\"expression\":\"idle\","
        "\"owner_client_id\":null,\"lease_epoch\":0,\"lease_remaining_ms\":0,\"uptime_ms\":123,"
        "\"study\":{\"session_id\":0,\"phase\":\"idle\",\"elapsed_ms\":0,\"target_ms\":0},"
        "\"alert_mode\":\"auto\",\"sound_threshold\":0.5,\"sound_level\":0,\"confirmation\":null}",
        body);
}

static void test_existing_registry_with_missing_blob_fails_closed(void)
{
    nvs_handle_t nvs;
    TEST_ASSERT_EQUAL(ESP_OK, nvs_open("pet_clients", NVS_READWRITE, &nvs));
    nvs_close(nvs);

    size_t count = 1;
    TEST_ASSERT_EQUAL(ESP_ERR_INVALID_STATE, credentials_count(&count));
    TEST_ASSERT_EQUAL_UINT32(0, count);
}

void __real_app_main(void);

void __wrap_app_main(void)
{
    __real_app_main();
    UNITY_BEGIN();
    RUN_TEST(test_fingerprint_hashes_spki_bytes_as_lowercase_hex);
    RUN_TEST(test_usb_decodes_the_three_operations);
    RUN_TEST(test_usb_rejects_invalid_frames);
    RUN_TEST(test_usb_enforces_the_full_line_limit);
    RUN_TEST(test_state_rejects_without_revealing_private_fields);
    RUN_TEST(test_state_includes_current_boot_and_uptime);
    RUN_TEST(test_existing_registry_with_missing_blob_fails_closed);
    UNITY_END();
}
