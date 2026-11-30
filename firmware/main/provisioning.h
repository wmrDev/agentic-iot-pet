#pragma once

#include "identity.h"

#define PROVISIONING_DURATION_US 300000000LL

typedef enum { USB_PARSE_OK, USB_PARSE_INVALID, USB_PARSE_TOO_LARGE } usb_parse_result_t;
typedef enum { USB_HELLO, USB_WIFI_SET, USB_OFFER_CREATE } usb_operation_t;

typedef struct {
    usb_operation_t op;
    char request_id[PET_UUID_SIZE];
    char ssid[33];
    char password[64];
    char client_kind[8];
} usb_request_t;

usb_parse_result_t provisioning_parse(const char *frame, size_t len, usb_request_t *out);
esp_err_t provisioning_run(const device_identity_t *identity, int64_t deadline_us);
