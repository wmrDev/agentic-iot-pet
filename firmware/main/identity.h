#pragma once

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "esp_err.h"

#ifndef PET_SECURE_NVS
#define PET_SECURE_NVS "pet_secure"
#endif
#define PET_UUID_SIZE 37
#define PET_FINGERPRINT_SIZE 65

typedef struct {
    char device_id[PET_UUID_SIZE];
    char boot_id[PET_UUID_SIZE];
    char fingerprint[PET_FINGERPRINT_SIZE];
    const uint8_t *certificate;
    size_t certificate_len;
    const uint8_t *private_key;
    size_t private_key_len;
} device_identity_t;

// The hardware entropy source must be enabled. Returned DER stays in the device.
esp_err_t identity_load(const device_identity_t **out);
esp_err_t identity_spki_fingerprint(const uint8_t *der, size_t len,
                                    char out[PET_FINGERPRINT_SIZE]);
bool identity_uuid_valid(const char *id);
void identity_generate_uuid(char id[PET_UUID_SIZE]);
