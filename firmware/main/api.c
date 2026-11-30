#include "api.h"

#include <inttypes.h>
#include <stdio.h>
#include <string.h>
#include <strings.h>

#include "credentials.h"
#include "esp_https_server.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "mbedtls/platform_util.h"

#define MAX_REQUEST_BODY 1024
#define BEARER_PREFIX "Bearer "
#define REJECTION "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",\"state\":null,\"code\":"

bool api_utf8_valid(const char *bytes, size_t len)
{
    const uint8_t *p = (const uint8_t *)bytes;
    for (size_t i = 0; i < len;) {
        const uint8_t first = p[i++];
        if (first <= 0x7f) {
            continue;
        }
        if (first < 0xc2 || first > 0xf4) {
            return false;
        }
        const size_t count = first < 0xe0 ? 1 : first < 0xf0 ? 2 : 3;
        if (count > len - i) {
            return false;
        }
        const uint8_t second = p[i];
        if ((first == 0xe0 && second < 0xa0) || (first == 0xed && second >= 0xa0) ||
            (first == 0xf0 && second < 0x90) || (first == 0xf4 && second >= 0x90)) {
            return false;
        }
        for (size_t j = 0; j < count; ++j) {
            if ((p[i++] & 0xc0) != 0x80) {
                return false;
            }
        }
    }
    return true;
}

const char *api_state_reply(bool authenticated, const char *boot_id, int64_t uptime_ms,
                            char body[API_STATE_BODY_SIZE])
{
    if (!authenticated) {
        strcpy(body, REJECTION "\"UNAUTHENTICATED\"}");
        return "401 Unauthorized";
    }
    snprintf(body, API_STATE_BODY_SIZE,
             "{\"version\":1,\"boot_id\":\"%s\",\"expression\":\"idle\",\"owner_client_id\":null,"
             "\"lease_epoch\":0,\"lease_remaining_ms\":0,\"uptime_ms\":%" PRIi64 "}",
             boot_id, uptime_ms);
    return "200 OK";
}

static bool bearer_authenticate(httpd_req_t *req)
{
    char value[sizeof(BEARER_PREFIX) + CREDENTIAL_LENGTH];
    const size_t len = httpd_req_get_hdr_value_len(req, "Authorization");
    const bool allowed =
        len == sizeof(value) - 1 &&
        httpd_req_get_hdr_value_str(req, "Authorization", value, sizeof(value)) == ESP_OK &&
        strncasecmp(value, BEARER_PREFIX, sizeof(BEARER_PREFIX) - 1) == 0 &&
        credentials_authenticate(value + sizeof(BEARER_PREFIX) - 1);
    mbedtls_platform_zeroize(value, sizeof(value));
    return allowed;
}

static bool json_content_type(httpd_req_t *req)
{
    const size_t len = httpd_req_get_hdr_value_len(req, "Content-Type");
    if (!len) {
        return req->content_len == 0;
    }
    char media[64];
    return httpd_req_get_hdr_value_str(req, "Content-Type", media, sizeof(media)) == ESP_OK &&
           (strcasecmp(media, "application/json") == 0 ||
            strcasecmp(media, "application/json; charset=utf-8") == 0);
}

static esp_err_t send_json(httpd_req_t *req, const char *status, const char *body)
{
    httpd_resp_set_status(req, status);
    httpd_resp_set_type(req, "application/json");
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_send(req, body, HTTPD_RESP_USE_STRLEN);
}

static esp_err_t transport_reject(httpd_req_t *req, const char *status, const char *body)
{
    httpd_resp_set_hdr(req, "Connection", "close");
    send_json(req, status, body);
    // Remaining request bytes must never be read as another request.
    return ESP_FAIL;
}

static esp_err_t get_state(httpd_req_t *req)
{
    if (!json_content_type(req)) {
        return transport_reject(req, "415 Unsupported Media Type",
                                REJECTION "\"UNSUPPORTED_MEDIA_TYPE\"}");
    }
    if (req->content_len > MAX_REQUEST_BODY) {
        return transport_reject(req, "413 Payload Too Large", REJECTION "\"MESSAGE_TOO_LARGE\"}");
    }
    if (req->content_len || httpd_req_get_hdr_value_len(req, "Transfer-Encoding")) {
        char body[MAX_REQUEST_BODY];
        const int64_t deadline = esp_timer_get_time() + 3000000;
        size_t received = 0;
        while (received < req->content_len && esp_timer_get_time() < deadline) {
            const int n = httpd_req_recv(req, body + received, req->content_len - received);
            if (n <= 0) {
                break;
            }
            received += n;
        }
        const bool invalid_utf8 = received == req->content_len && !api_utf8_valid(body, received);
        mbedtls_platform_zeroize(body, sizeof(body));
        if (invalid_utf8) {
            return transport_reject(req, "415 Unsupported Media Type",
                                    REJECTION "\"UNSUPPORTED_MEDIA_TYPE\"}");
        }
        return transport_reject(req, "400 Bad Request", REJECTION "\"INVALID_MESSAGE\"}");
    }

    const device_identity_t *identity = req->user_ctx;
    const bool authenticated = bearer_authenticate(req);
    char body[API_STATE_BODY_SIZE];
    const char *status = api_state_reply(authenticated, identity->boot_id,
                                         esp_timer_get_time() / 1000, body);
    if (!authenticated) {
        httpd_resp_set_hdr(req, "WWW-Authenticate", "Bearer");
    }
    return send_json(req, status, body);
}

esp_err_t api_start(const device_identity_t *identity)
{
    // The IDF parser can include header values in its debug logging.
    esp_log_level_set("httpd_parse", ESP_LOG_WARN);
    httpd_ssl_config_t config = HTTPD_SSL_CONFIG_DEFAULT();
    config.port_secure = PET_HTTPS_PORT;
    config.servercert = identity->certificate;
    config.servercert_len = identity->certificate_len;
    config.prvtkey_pem = identity->private_key;
    config.prvtkey_len = identity->private_key_len;
    config.httpd.max_open_sockets = 3;
    config.httpd.lru_purge_enable = true;
    config.httpd.recv_wait_timeout = 3;
    config.httpd.send_wait_timeout = 3;
    httpd_handle_t server;
    esp_err_t err = httpd_ssl_start(&server, &config);
    if (err != ESP_OK) {
        return err;
    }

    const httpd_uri_t state = {
        .uri = "/v1/state",
        .method = HTTP_GET,
        .handler = get_state,
        .user_ctx = (void *)identity,
    };
    err = httpd_register_uri_handler(server, &state);
    if (err != ESP_OK) {
        httpd_ssl_stop(server);
    }
    return err;
}
