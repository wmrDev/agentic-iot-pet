#pragma once

#include <stdbool.h>
#include <stddef.h>

#include "esp_err.h"

#define CREDENTIAL_LENGTH 43

esp_err_t credentials_count(size_t *count);
bool credentials_authenticate(const char *credential);
// Called by the device's serialized registration path after physical confirmation.
esp_err_t credentials_register(const char *client_id, const char *kind, const char *name,
                               const char *credential);
