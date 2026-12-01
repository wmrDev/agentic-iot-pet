#include "provisioning.h"

#include <stdio.h>
#include <string.h>


#include "api.h"
#include "cJSON.h"
#include "credentials.h"
#include "driver/usb_serial_jtag.h"
#include "driver/usb_serial_jtag_vfs.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "mbedtls/platform_util.h"
#include "net.h"
#include "pairing.h"

#define USB_PREFIX "@pp1 "
#define USB_PREFIX_LEN (sizeof(USB_PREFIX) - 1)
#define USB_MAX_FRAME 1024

static bool decode_request(const cJSON *root, usb_request_t *out)
{
    const cJSON *version = cJSON_GetObjectItemCaseSensitive(root, "version");
    const char *id = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "request_id"));
    const char *op = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "op"));
    if (!cJSON_IsObject(root) || !cJSON_IsNumber(version) || version->valueint != 1 ||
        !identity_uuid_valid(id) || !op) {
        return false;
    }

    // Every required name must exist and the member count must match the schema.
    const int fields = cJSON_GetArraySize(root);
    if (strcmp(op, "hello") == 0 && fields == 3) {
        out->op = USB_HELLO;
    } else if (strcmp(op, "wifi.set") == 0 && fields == 5) {
        const char *ssid = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "ssid"));
        const char *pass = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "password"));
        if (!ssid || !pass || !net_profile_valid(ssid, pass)) {
            return false;
        }
        out->op = USB_WIFI_SET;
        strcpy(out->ssid, ssid);
        strcpy(out->password, pass);
    } else if (strcmp(op, "offer.create") == 0 && fields == 4) {
        const char *kind = cJSON_GetStringValue(cJSON_GetObjectItemCaseSensitive(root, "client_kind"));
        if (!credentials_kind_valid(kind)) {
            return false;
        }
        out->op = USB_OFFER_CREATE;
        strcpy(out->client_kind, kind);
    } else {
        return false;
    }
    memcpy(out->request_id, id, sizeof(out->request_id));
    return true;
}

usb_parse_result_t provisioning_parse(const char *frame, size_t len, usb_request_t *out)
{
    mbedtls_platform_zeroize(out, sizeof(*out));
    if (len > USB_MAX_FRAME) {
        return USB_PARSE_TOO_LARGE;
    }
    if (len <= USB_PREFIX_LEN || memcmp(frame, USB_PREFIX, USB_PREFIX_LEN) != 0 ||
        frame[len - 1] != '\n') {
        return USB_PARSE_INVALID;
    }
    const size_t json_len = len - USB_PREFIX_LEN - 1;
    const char *payload = frame + USB_PREFIX_LEN;
    if (memchr(payload, '\n', json_len) || !api_utf8_valid(payload, json_len) ||
        !api_flat_json(payload, json_len)) {
        return USB_PARSE_INVALID;
    }
    char json[USB_MAX_FRAME];
    memcpy(json, frame + USB_PREFIX_LEN, json_len);
    json[json_len] = '\0';
    cJSON *root = cJSON_ParseWithLengthOpts(json, json_len + 1, NULL, true);
    mbedtls_platform_zeroize(json, json_len + 1);
    const bool valid = decode_request(root, out);
    cJSON *entry;
    cJSON_ArrayForEach(entry, root) {
        if (cJSON_IsString(entry)) {
            mbedtls_platform_zeroize(entry->valuestring, strlen(entry->valuestring));
        }
    }
    cJSON_Delete(root);
    return valid ? USB_PARSE_OK : USB_PARSE_INVALID;
}

static void send_reply(const usb_request_t *request, const char *code, const char *details)
{
    static const char *const ops[] = {"\"hello\"", "\"wifi.set\"", "\"offer.create\""};
    char id[PET_UUID_SIZE + 2] = "null";
    char error[40] = "null";
    if (request) {
        snprintf(id, sizeof(id), "\"%s\"", request->request_id);
    }
    if (code) {
        snprintf(error, sizeof(error), "\"%s\"", code);
    }
    char line[512];
    const int len = snprintf(line, sizeof(line),
                             "\n" USB_PREFIX "{\"version\":1,\"op\":%s,\"request_id\":%s,"
                             "\"status\":\"%s\",\"code\":%s%s}\n",
                             request ? ops[request->op] : "null", id,
                             code ? "rejected" : "applied", error, details);
    if (len > 0 && (size_t)len < sizeof(line) &&
        usb_serial_jtag_write_bytes(line, len, pdMS_TO_TICKS(100)) != len) {
        ESP_LOGW("PET_USB", "Could not queue the USB response");
    }
    mbedtls_platform_zeroize(line, sizeof(line));
}

static void handle_frame(const char *line, size_t len, const device_identity_t *identity,
                         int64_t deadline_us)
{
    usb_request_t request;
    const usb_parse_result_t parsed = provisioning_parse(line, len, &request);
    const char *code = NULL;
    char details[384] = "";
    if (esp_timer_get_time() >= deadline_us) {
        code = "PROVISIONING_INACTIVE";
    } else if (parsed != USB_PARSE_OK) {
        code = parsed == USB_PARSE_TOO_LARGE ? "MESSAGE_TOO_LARGE" : "INVALID_MESSAGE";
    } else if (request.op == USB_HELLO) {
        char host[NET_HOST_SIZE];
        char host_json[NET_HOST_SIZE + 2] = "null";
        if (net_host(host)) {
            snprintf(host_json, sizeof(host_json), "\"%s\"", host);
        }
        snprintf(details, sizeof(details),
                 ",\"device_id\":\"%s\",\"fingerprint\":\"%s\",\"port\":%d,\"host\":%s",
                 identity->device_id, identity->fingerprint, PET_HTTPS_PORT, host_json);
    } else if (request.op == USB_WIFI_SET) {
        char host[NET_HOST_SIZE];
        if (net_provision(request.ssid, request.password, deadline_us, host) == ESP_OK) {
            snprintf(details, sizeof(details), ",\"host\":\"%s\"", host);
        } else {
            code = "WIFI_FAILED";
        }
    } else {
        char host[NET_HOST_SIZE];
        char offer[API_REPLY_SIZE];
        bool has_host = net_host(host);
        code = pairing_usb_offer(identity, has_host ? host : NULL, request.request_id,
                                 request.client_kind, offer);
        if (!code) {
            snprintf(details, sizeof(details), ",\"offer\":%.*s", (int)sizeof(details) - 10, offer);
        } else {
            strcpy(details, ",\"offer\":null");
        }
        mbedtls_platform_zeroize(offer, sizeof(offer));
    }
    send_reply(parsed == USB_PARSE_OK ? &request : NULL, code, details);
    mbedtls_platform_zeroize(&request, sizeof(request));
    mbedtls_platform_zeroize(details, sizeof(details));
}

esp_err_t provisioning_run(const device_identity_t *identity, int64_t deadline_us)
{
    usb_serial_jtag_driver_config_t config = {.tx_buffer_size = 1024, .rx_buffer_size = 2048};
    esp_err_t err = usb_serial_jtag_driver_install(&config);
    if (err != ESP_OK) {
        return err;
    }
    usb_serial_jtag_vfs_use_driver();

    char frame[USB_MAX_FRAME];
    size_t len = 0;
    uint8_t bytes[64];
    for (;;) {
        const int received = usb_serial_jtag_read_bytes(bytes, sizeof(bytes), pdMS_TO_TICKS(100));
        for (int i = 0; i < received; ++i) {
            if (len < sizeof(frame)) {
                frame[len] = (char)bytes[i];
            }
            if (len <= sizeof(frame)) {
                ++len;
            }
            if (bytes[i] == '\n') {
                if (len >= USB_PREFIX_LEN && memcmp(frame, USB_PREFIX, USB_PREFIX_LEN) == 0) {
                    handle_frame(frame, len, identity, deadline_us);
                }
                mbedtls_platform_zeroize(frame, sizeof(frame));
                len = 0;
            }
        }
        mbedtls_platform_zeroize(bytes, sizeof(bytes));
    }
}
