#include "api.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "authority.h"
#include "cJSON.h"
#include "credentials.h"
#include "esp_https_server.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "events.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "lwip/sockets.h"
#include "mbedtls/platform_util.h"
#include "net.h"
#include "pairing.h"
#include "settings.h"

#define BODY_TIMEOUT_US 3000000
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

static bool digit(char byte)
{
    return byte >= '0' && byte <= '9';
}

static bool number_token(const char *body, size_t len, size_t *cursor, bool *noninteger)
{
    size_t i = *cursor;
    *noninteger = body[i] == '-';
    i += *noninteger;
    if (i == len || !digit(body[i]) ||
        (body[i] == '0' && i + 1 < len && digit(body[i + 1]))) {
        return false;
    }
    while (i < len && digit(body[i])) {
        ++i;
    }
    if (i < len && body[i] == '.') {
        *noninteger = true;
        if (++i == len || !digit(body[i])) {
            return false;
        }
        while (i < len && digit(body[i])) {
            ++i;
        }
    }
    if (i < len && (body[i] == 'e' || body[i] == 'E')) {
        *noninteger = true;
        ++i;
        if (i < len && (body[i] == '+' || body[i] == '-')) {
            ++i;
        }
        if (i == len || !digit(body[i])) {
            return false;
        }
        while (i < len && digit(body[i])) {
            ++i;
        }
    }
    *cursor = i - 1;
    return true;
}

static bool ratio_key(const char *key, size_t len)
{
    cJSON *item = cJSON_ParseWithLength(key, len);
    const char *name = cJSON_GetStringValue(item);
    const bool valid = name &&
                       (strcmp(name, "sound_threshold") == 0 || strcmp(name, "sound_hysteresis") == 0);
    cJSON_Delete(item);
    return valid;
}

// cJSON decodes numbers as doubles. Check the wire tokens before that loses their spelling.
bool api_json_objects(const char *body, size_t len, unsigned max_depth)
{
    bool quoted = false;
    bool object = false;
    unsigned depth = 0;
    size_t string_start = 0, string_end = 0, key_start = 0, key_end = 0;
    for (size_t i = 0; i < len; ++i) {
        const unsigned char byte = body[i];
        if (quoted) {
            if (byte < 0x20) {
                return false;
            }
            if (byte == '\\') {
                if (++i == len || (body[i] == 'u' &&
                    (len - i < 5 || memcmp(body + i + 1, "0000", 4) == 0))) {
                    return false;
                }
                if (body[i] == 'u') {
                    for (size_t j = 1; j <= 4; ++j) {
                        if (!body[i + j] || !strchr("0123456789abcdefABCDEF", body[i + j])) {
                            return false;
                        }
                    }
                    i += 4;
                }
            } else if (byte == '"') {
                quoted = false;
                string_end = i + 1;
            }
        } else if (byte == '"') {
            quoted = true;
            string_start = i;
        } else if (byte == '{') {
            if ((object && !depth) || ++depth > max_depth) {
                return false;
            }
            object = true;
        } else if (byte == '}') {
            if (!depth) {
                return false;
            }
            --depth;
        } else if (byte == ':') {
            key_start = string_start;
            key_end = string_end;
        } else if (digit(byte) || byte == '-') {
            bool noninteger;
            if (!number_token(body, len, &i, &noninteger) ||
                (noninteger && (depth != 2 || key_end <= key_start ||
                                !ratio_key(body + key_start, key_end - key_start)))) {
                return false;
            }
        } else if (depth == 2 && len - i >= 4 && memcmp(body + i, "true", 4) == 0) {
            i += 3;
        } else if (depth == 2 && len - i >= 5 && memcmp(body + i, "false", 5) == 0) {
            i += 4;
        } else if (depth == 2 && len - i >= 4 && memcmp(body + i, "null", 4) == 0) {
            i += 3;
        } else if (!byte || !strchr(" \t\r\n,", byte)) {
            return false;
        }
    }
    return object && !quoted && depth == 0;
}

bool api_flat_json(const char *body, size_t len)
{
    return api_json_objects(body, len, 1);
}

const char *api_state_reply(bool authenticated, const char *boot_id, int64_t uptime_ms,
                            char body[API_STATE_BODY_SIZE])
{
    if (!authenticated) {
        strcpy(body, REJECTION "\"UNAUTHENTICATED\"}");
        return "401 Unauthorized";
    }
    authority_format_state(body, API_STATE_BODY_SIZE, boot_id, NULL,
                           (authority_snapshot_t){.uptime_ms = uptime_ms,
                               .pet.sound_threshold = settings_defaults().sound_threshold});
    return "200 OK";
}

static bool is_post(api_route_t route)
{
    return route == API_PAIR || route == API_OFFERS || route == API_REVOKE ||
           (api_authority_route(route) && route != API_STATE);
}

static const char *skip_whitespace(const char *value)
{
    return value + strspn(value, " \t");
}

static bool json_media_type(const char *value)
{
    const char json[] = "application/json";
    const char charset[] = "charset";
    value = skip_whitespace(value);
    if (strncasecmp(value, json, sizeof(json) - 1) != 0) {
        return false;
    }
    value = skip_whitespace(value + sizeof(json) - 1);
    if (!*value) {
        return true;
    }
    if (*value++ != ';') {
        return false;
    }
    value = skip_whitespace(value);
    if (strncasecmp(value, charset, sizeof(charset) - 1) != 0) {
        return false;
    }
    value = skip_whitespace(value + sizeof(charset) - 1);
    if (*value++ != '=') {
        return false;
    }
    value = skip_whitespace(value);
    const bool quoted = *value == '"';
    if (quoted) {
        ++value;
    }
    if (strncasecmp(value, "utf-8", 5) != 0) {
        return false;
    }
    value += 5;
    return (!quoted || *value++ == '"') && !*skip_whitespace(value);
}

static int transport_status(api_route_t route, const char *media, size_t len)
{
    const bool accepted = media ? json_media_type(media) : !len && !is_post(route);
    if (!accepted) {
        return 415;
    }
    return len > API_REQUEST_LIMIT ? 413 : 0;
}

static int transport_error(api_route_t route, int status, char reply[API_REPLY_SIZE])
{
    const char *code = status == 415 ? "UNSUPPORTED_MEDIA_TYPE" :
                       status == 413 ? "MESSAGE_TOO_LARGE" : "INVALID_MESSAGE";
    const char *fields = route == API_PAIR ? "\"confirmation\":null,\"pairing\":null" :
                         route == API_OFFERS ? "\"offer\":null" : "\"state\":null";
    snprintf(reply, API_REPLY_SIZE,
             "{\"version\":1,\"request_id\":null,\"status\":\"rejected\",%s,\"code\":\"%s\"}",
             fields, code);
    return status;
}

static const char *bearer_token(const char *authorization)
{
    return authorization &&
        strncasecmp(authorization, BEARER_PREFIX, sizeof(BEARER_PREFIX) - 1) == 0 ?
        authorization + sizeof(BEARER_PREFIX) - 1 : NULL;
}

int api_process(api_route_t route, const device_identity_t *identity, const char *host,
                const char *authorization, const char *media, const char *body, size_t len,
                char reply[API_REPLY_SIZE])
{
    const char *bearer = bearer_token(authorization);
    if (route == API_UNKNOWN || route == API_WRONG_METHOD) {
        if (!credentials_authenticate(bearer)) {
            api_state_reply(false, NULL, 0, reply);
            return 401;
        }
        bool method = route == API_WRONG_METHOD;
        snprintf(reply, API_REPLY_SIZE, REJECTION "\"%s\"}",
                 method ? "METHOD_NOT_ALLOWED" : "NOT_FOUND");
        return method ? 405 : 404;
    }

    int status = transport_status(route, media, len);
    if (!status && !api_utf8_valid(body, len)) {
        status = 415;
    }
    if (!status && ((route == API_PAIR && authorization) || (!is_post(route) && len))) {
        status = 400;
    }
    if (status) {
        if (api_authority_route(route) && !credentials_authenticate(bearer)) {
            api_state_reply(false, NULL, 0, reply);
            return 401;
        }
        return transport_error(route, status, reply);
    }
    return pairing_process(route, identity, host, bearer, body, len, reply);
}

static const char *http_status(int status)
{
    switch (status) {
    case 200: return "200 OK";
    case 202: return "202 Accepted";
    case 400: return "400 Bad Request";
    case 401: return "401 Unauthorized";
    case 403: return "403 Forbidden";
    case 404: return "404 Not Found";
    case 405: return "405 Method Not Allowed";
    case 408: return "408 Request Timeout";
    case 409: return "409 Conflict";
    case 413: return "413 Payload Too Large";
    case 415: return "415 Unsupported Media Type";
    default: return "500 Internal Server Error";
    }
}

static esp_err_t send_json(httpd_req_t *req, int status, const char *body, bool close)
{
    httpd_resp_set_status(req, http_status(status));
    httpd_resp_set_type(req, "application/json");
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    if (status == 401) {
        httpd_resp_set_hdr(req, "WWW-Authenticate", "Bearer");
    }
    if (close) {
        httpd_resp_set_hdr(req, "Connection", "close");
    }
    esp_err_t err = httpd_resp_send(req, body, HTTPD_RESP_USE_STRLEN);
    return close ? ESP_FAIL : err;
}

// The HTTP server has one handler task. The timer interrupts a receive even
// inside a fragmented TLS record, where an idle socket timeout can restart.
static const device_identity_t *s_identity;
static esp_timer_handle_t s_body_timer;
static SemaphoreHandle_t s_body_lock;
static int s_body_fd = -1;
static int64_t s_body_deadline;

static void abort_body_read(void *arg)
{
    (void)arg;
    xSemaphoreTake(s_body_lock, portMAX_DELAY);
    if (s_body_fd >= 0 && esp_timer_get_time() >= s_body_deadline) {
        shutdown(s_body_fd, SHUT_RD);
    }
    xSemaphoreGive(s_body_lock);
}

static bool read_body(httpd_req_t *req, char *body)
{
    if (!req->content_len) {
        return true;
    }
    xSemaphoreTake(s_body_lock, portMAX_DELAY);
    s_body_fd = httpd_req_to_sockfd(req);
    s_body_deadline = esp_timer_get_time() + BODY_TIMEOUT_US;
    esp_err_t armed = esp_timer_start_once(s_body_timer, BODY_TIMEOUT_US);
    xSemaphoreGive(s_body_lock);
    size_t received = 0;
    while (armed == ESP_OK && received < req->content_len && esp_timer_get_time() < s_body_deadline) {
        int n = httpd_req_recv(req, body + received, req->content_len - received);
        if (n <= 0) {
            break;
        }
        received += n;
    }
    xSemaphoreTake(s_body_lock, portMAX_DELAY);
    bool complete = received == req->content_len && esp_timer_get_time() < s_body_deadline;
    s_body_fd = -1;
    esp_timer_stop(s_body_timer);
    xSemaphoreGive(s_body_lock);
    return complete;
}

static const char *header(httpd_req_t *req, const char *name, char *value, size_t capacity)
{
    esp_err_t err = httpd_req_get_hdr_value_str(req, name, value, capacity);
    if (err == ESP_ERR_NOT_FOUND) {
        return NULL;
    }
    return err == ESP_OK ? value : "";
}

static esp_err_t handle_route(httpd_req_t *req, api_route_t route)
{
    char auth[sizeof(BEARER_PREFIX) + CREDENTIAL_LENGTH] = "";
    char media[64];
    char body[API_REQUEST_LIMIT];
    char reply[API_REPLY_SIZE];
    const char *authorization = header(req, "Authorization", auth, sizeof(auth));
    const char *content_type = header(req, "Content-Type", media, sizeof(media));
    const device_identity_t *identity = s_identity;
    bool close = route == API_UNKNOWN || route == API_WRONG_METHOD;
    const bool unauthorized = api_authority_route(route) &&
                              !credentials_authenticate(bearer_token(authorization));
    int status = close || unauthorized ? 0 : transport_status(route, content_type, req->content_len);
    if (unauthorized) {
        close = true;
        status = 401;
        api_state_reply(false, NULL, 0, reply);
    } else if (status) {
        close = true;
        transport_error(route, status, reply);
    } else if (close) {
        status = api_process(route, identity, NULL, authorization, NULL, NULL, 0, reply);
    } else if (header(req, "Transfer-Encoding", body, 1)) {
        close = true;
        status = transport_error(route, 400, reply);
    } else if (!read_body(req, body)) {
        close = true;
        status = transport_error(route, 408, reply);
    } else {
        char host[NET_HOST_SIZE];
        bool has_host = route == API_OFFERS && net_host(host);
        status = api_process(route, identity, has_host ? host : NULL, authorization, content_type,
                             body, req->content_len, reply);
    }
    esp_err_t err = send_json(req, status, reply, close);
    mbedtls_platform_zeroize(auth, sizeof(auth));
    mbedtls_platform_zeroize(body, sizeof(body));
    mbedtls_platform_zeroize(reply, sizeof(reply));
    return err;
}

static esp_err_t handle_registered(httpd_req_t *req)
{
    return handle_route(req, (api_route_t)(uintptr_t)req->user_ctx);
}

static esp_err_t handle_events(httpd_req_t *req)
{
    char auth[sizeof(BEARER_PREFIX) + CREDENTIAL_LENGTH] = "";
    const bool authorized = credentials_authenticate(bearer_token(header(req, "Authorization", auth, sizeof(auth))));
    mbedtls_platform_zeroize(auth, sizeof(auth));
    char rejection[API_REPLY_SIZE];
    if (!authorized) {
        api_state_reply(false, NULL, 0, rejection);
        return send_json(req, 401, rejection, true);
    }

    char media[64];
    int status = transport_status(API_STATE, header(req, "Content-Type", media, sizeof(media)), req->content_len);
    if (!status && (req->content_len || header(req, "Transfer-Encoding", media, sizeof(media)))) {
        status = 400;
    }
    if (status) {
        transport_error(API_STATE, status, rejection);
        return send_json(req, status, rejection, true);
    }

    char query[EVENT_QUERY_SIZE];
    const char *raw = strchr(req->uri, '?');
    if (raw && httpd_req_get_url_query_str(req, query, sizeof(query)) != ESP_OK) {
        transport_error(API_STATE, 400, rejection);
        return send_json(req, 400, rejection, false);
    }
    event_page_t page;
    status = events_read(s_identity->boot_id, raw ? query : NULL, &page);
    if (status == 400) {
        transport_error(API_STATE, status, rejection);
        return send_json(req, status, rejection, false);
    }
    if (status == 409) {
        strcpy(rejection, REJECTION "\"STALE_BOOT\"}");
        return send_json(req, status, rejection, false);
    }

    char *reply = malloc(EVENT_REPLY_SIZE);
    if (!reply || !events_format(s_identity->boot_id, &page, reply)) {
        free(reply);
        strcpy(rejection, REJECTION "\"INTERNAL_ERROR\"}");
        return send_json(req, 500, rejection, true);
    }
    esp_err_t err = send_json(req, status, reply, false);
    free(reply);
    return err;
}

static esp_err_t handle_unknown(httpd_req_t *req, httpd_err_code_t error)
{
    return handle_route(req, error == HTTPD_405_METHOD_NOT_ALLOWED ? API_WRONG_METHOD : API_UNKNOWN);
}

esp_err_t api_start(const device_identity_t *identity)
{
    s_body_lock = xSemaphoreCreateMutex();
    if (!s_body_lock) {
        return ESP_ERR_NO_MEM;
    }
    const esp_timer_create_args_t timer = {.callback = abort_body_read, .name = "https_body"};
    esp_err_t err = esp_timer_create(&timer, &s_body_timer);
    if (err != ESP_OK) {
        vSemaphoreDelete(s_body_lock);
        return err;
    }
    // The IDF parser can include header values in its debug logging.
    esp_log_level_set("httpd_parse", ESP_LOG_WARN);
    static const httpd_uri_t routes[] = {
        { .uri = "/v1/state", .method = HTTP_GET, .handler = handle_registered,
          .user_ctx = (void *)API_STATE },
        { .uri = "/v1/events", .method = HTTP_GET, .handler = handle_events },
        { .uri = "/v1/control/acquire", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_ACQUIRE },
        { .uri = "/v1/control/renew", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_RENEW },
        { .uri = "/v1/control/release", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_RELEASE },
        { .uri = "/v1/commands", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_COMMANDS },
        { .uri = "/v1/pair", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_PAIR },
        { .uri = "/v1/pair/offers", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_OFFERS },
        { .uri = "/v1/clients", .method = HTTP_GET, .handler = handle_registered,
          .user_ctx = (void *)API_CLIENTS },
        { .uri = "/v1/clients/revoke", .method = HTTP_POST, .handler = handle_registered,
          .user_ctx = (void *)API_REVOKE },
    };
    httpd_ssl_config_t config = HTTPD_SSL_CONFIG_DEFAULT();
    config.port_secure = PET_HTTPS_PORT;
    config.servercert = identity->certificate;
    config.servercert_len = identity->certificate_len;
    config.prvtkey_pem = identity->private_key;
    config.prvtkey_len = identity->private_key_len;
    s_identity = identity;
    config.httpd.max_uri_handlers = sizeof(routes) / sizeof(routes[0]);
    config.httpd.max_open_sockets = 3;
    config.httpd.lru_purge_enable = true;
    config.httpd.recv_wait_timeout = 3;
    config.httpd.send_wait_timeout = 3;
    httpd_handle_t server;
    err = httpd_ssl_start(&server, &config);
    if (err == ESP_OK) {
        for (size_t i = 0; i < sizeof(routes) / sizeof(routes[0]) && err == ESP_OK; ++i) {
            err = httpd_register_uri_handler(server, &routes[i]);
        }
        if (err == ESP_OK) {
            err = httpd_register_err_handler(server, HTTPD_404_NOT_FOUND, handle_unknown);
        }
        if (err == ESP_OK) {
            err = httpd_register_err_handler(server, HTTPD_405_METHOD_NOT_ALLOWED, handle_unknown);
        }
        if (err != ESP_OK) {
            httpd_ssl_stop(server);
        }
    }
    if (err != ESP_OK) {
        esp_timer_delete(s_body_timer);
        vSemaphoreDelete(s_body_lock);
    }
    return err;
}
