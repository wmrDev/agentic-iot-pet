#include "api.h"
#include "credentials.h"
#include "esp_https_server.h"
#include "events.h"
#include "identity.h"
#include "nvs_flash.h"
#include "unity.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define BOOT "11111111-1111-4111-8111-111111111111"
#define NEW_BOOT "22222222-2222-4222-8222-222222222222"

// Heap, not .bss: the test app already holds several 16 KB telemetry buffers in DRAM.
static telemetry_t *telemetry;

static void populate(uint32_t count)
{
    if (telemetry == NULL) {
        telemetry = malloc(sizeof(*telemetry));
        TEST_ASSERT_NOT_NULL(telemetry);
    }
    telemetry_init(telemetry);
    events_attach(telemetry);
    for (uint32_t n = 1; n <= count; ++n) {
        events_record(n, TELEMETRY_EVENT_TOUCH, n);
    }
}

static void test_events_pagination(void)
{
    populate(33);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, NULL, &page));
    TEST_ASSERT_EQUAL_UINT32(32, page.count);
    TEST_ASSERT_EQUAL_UINT32(1, page.events[0].seq);
    TEST_ASSERT_EQUAL_UINT32(32, page.last_sequence);
    TEST_ASSERT_FALSE(page.gap);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "last_sequence=32&boot_id=" BOOT, &page));
    TEST_ASSERT_EQUAL_UINT32(1, page.count);
    TEST_ASSERT_EQUAL_UINT32(33, page.events[0].seq);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=33", &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
    TEST_ASSERT_EQUAL_UINT32(33, page.last_sequence);
}

static void test_events_gap(void)
{
    populate(66);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=1", &page));
    TEST_ASSERT_TRUE(page.gap);
    TEST_ASSERT_EQUAL_UINT32(3, page.events[0].seq);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=2", &page));
    TEST_ASSERT_FALSE(page.gap);
}

static void test_events_new_boot_rejects_old_cursor(void)
{
    populate(0);
    event_page_t page;
    TEST_ASSERT_EQUAL(409, events_read(NEW_BOOT, "boot_id=" BOOT "&last_sequence=0", &page));
    TEST_ASSERT_EQUAL(200, events_read(NEW_BOOT, NULL, &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
    TEST_ASSERT_EQUAL_UINT32(0, page.last_sequence);
}

static void test_events_validate_the_entire_cursor(void)
{
    populate(66);
    event_page_t page;
    const char *invalid[] = {
        "", "boot_id=" BOOT, "last_sequence=0", "boot_id=" BOOT "&last_sequence=00",
        "boot_id=" BOOT "&last_sequence=67", "boot_id=" BOOT "&last_sequence=4294967296",
        "boot_id=" BOOT "&last_sequence=0&last_sequence=1",
        "boot_id=" BOOT "&last_sequence=0&", "boot_id=" BOOT "&last_sequence=-1",
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); ++i) {
        TEST_ASSERT_EQUAL_MESSAGE(400, events_read(BOOT, invalid[i], &page), invalid[i]);
    }
}

static void test_events_sequence_does_not_wrap(void)
{
    populate(0);
    telemetry->event_next_seq = UINT32_MAX;
    events_record(1, TELEMETRY_EVENT_TOUCH, 1);
    events_record(2, TELEMETRY_EVENT_TOUCH, 2);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=4294967294", &page));
    TEST_ASSERT_EQUAL_UINT32(1, page.count);
    TEST_ASSERT_EQUAL_UINT32(UINT32_MAX, page.events[0].seq);
    TEST_ASSERT_EQUAL_UINT32(1, page.events[0].value);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=4294967295", &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
}

/* Drive the registered HTTP handler with fake transport, real auth and cursor checks. */
static httpd_uri_t events_route;
static bool capture_http;
static const char *authorization;
static const char *response_status;
static char response_body[256];

esp_err_t __wrap_httpd_ssl_start(httpd_handle_t *server, httpd_ssl_config_t *config)
{
    (void)config;
    *server = &events_route;
    return ESP_OK;
}

esp_err_t __wrap_httpd_register_uri_handler(httpd_handle_t server, const httpd_uri_t *route)
{
    if (server == &events_route && strcmp(route->uri, "/v1/events") == 0) {
        events_route = *route;
    }
    return ESP_OK;
}

esp_err_t __wrap_httpd_register_err_handler(httpd_handle_t server, httpd_err_code_t code,
                                           httpd_err_handler_func_t handler)
{
    (void)server;
    (void)code;
    (void)handler;
    return ESP_OK;
}

esp_err_t __wrap_httpd_req_get_hdr_value_str(httpd_req_t *req, const char *key, char *out, size_t cap)
{
    (void)req;
    if (strcmp(key, "Authorization") != 0 || !authorization) {
        return ESP_ERR_NOT_FOUND;
    }
    return strlcpy(out, authorization, cap) < cap ? ESP_OK : ESP_ERR_HTTPD_RESULT_TRUNC;
}

esp_err_t __wrap_httpd_req_get_url_query_str(httpd_req_t *req, char *out, size_t cap)
{
    return strlcpy(out, strchr(req->uri, '?') + 1, cap) < cap ? ESP_OK : ESP_ERR_HTTPD_RESULT_TRUNC;
}

esp_err_t __wrap_httpd_resp_set_status(httpd_req_t *req, const char *status)
{
    (void)req;
    response_status = status;
    return ESP_OK;
}

esp_err_t __wrap_httpd_resp_set_type(httpd_req_t *req, const char *type)
{
    (void)req;
    (void)type;
    return ESP_OK;
}

esp_err_t __wrap_httpd_resp_set_hdr(httpd_req_t *req, const char *key, const char *value)
{
    (void)req;
    (void)key;
    (void)value;
    return ESP_OK;
}

esp_err_t __wrap_httpd_resp_send(httpd_req_t *req, const char *body, ssize_t len)
{
    (void)req;
    (void)len;
    if (capture_http) {
        strlcpy(response_body, body, sizeof(response_body));
    }
    return ESP_OK;
}

static void expect_events_response(httpd_req_t *request, const char *auth, const char *status,
                                   const char *body)
{
    request->user_ctx = events_route.user_ctx;
    authorization = auth;
    capture_http = true;
    response_status = NULL;
    response_body[0] = 0;
    events_route.handler(request);
    capture_http = false;
    TEST_ASSERT_EQUAL_STRING(status, response_status);
    TEST_ASSERT_EQUAL_STRING(body, response_body);
}

#define EXPECT_HTTP(path, auth, status, body) \
    expect_events_response(&(httpd_req_t){.uri = path, .method = HTTP_GET}, auth, status, body)

static void test_http_events_rejects_without_leaking_state(void)
{
    static const device_identity_t identity = {.boot_id = NEW_BOOT};
    char fake_auth[sizeof("Bearer ") + CREDENTIAL_LENGTH] = "Bearer ";
    memset(fake_auth + sizeof("Bearer ") - 1, 'A', CREDENTIAL_LENGTH);
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_erase_partition(PET_SECURE_NVS));
    TEST_ASSERT_EQUAL(ESP_OK, nvs_flash_init_partition(PET_SECURE_NVS));
    TEST_ASSERT_EQUAL(ESP_OK, credentials_register(BOOT, "android", "Unity", fake_auth + 7));
    TEST_ASSERT_EQUAL(ESP_OK, api_start(&identity));
    TEST_ASSERT_NOT_NULL(events_route.handler);

    static const char rejection[] =
        "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",\"state\":null,\"code\":";
    char body[160];
    snprintf(body, sizeof(body), "%s\"UNAUTHENTICATED\"}", rejection);
    EXPECT_HTTP("/v1/events?invalid", NULL, "401 Unauthorized", body);
    EXPECT_HTTP("/v1/events", "Bearer invalid", "401 Unauthorized", body);
    snprintf(body, sizeof(body), "%s\"INVALID_MESSAGE\"}", rejection);
    EXPECT_HTTP("/v1/events?invalid", fake_auth, "400 Bad Request", body);
    snprintf(body, sizeof(body), "%s\"STALE_BOOT\"}", rejection);
    EXPECT_HTTP("/v1/events?boot_id=" BOOT "&last_sequence=0", fake_auth, "409 Conflict", body);
    TEST_ASSERT_EQUAL(ESP_OK, credentials_revoke(BOOT));
    snprintf(body, sizeof(body), "%s\"UNAUTHENTICATED\"}", rejection);
    EXPECT_HTTP("/v1/events?boot_id=" BOOT "&last_sequence=0", fake_auth, "401 Unauthorized", body);
}

void run_events_tests(void)
{
    UNITY_BEGIN();
    RUN_TEST(test_events_pagination);
    RUN_TEST(test_events_gap);
    RUN_TEST(test_events_new_boot_rejects_old_cursor);
    RUN_TEST(test_events_validate_the_entire_cursor);
    RUN_TEST(test_events_sequence_does_not_wrap);
    RUN_TEST(test_http_events_rejects_without_leaking_state);
    UNITY_END();
}
