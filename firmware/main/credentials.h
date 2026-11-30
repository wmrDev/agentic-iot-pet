#pragma once

#include <stdbool.h>
#include <stddef.h>

#include "identity.h"

#define CREDENTIAL_LENGTH 43
#define CLIENT_LIMIT 4

typedef struct {
    char id[PET_UUID_SIZE];
    char kind[8];
    char name[33];
} client_info_t;

esp_err_t credentials_count(size_t *count);
esp_err_t credentials_clear(void);
bool credentials_kind_valid(const char *kind);
bool credentials_name_valid(const char *name);
bool credentials_identify(const char *credential, char client_id[PET_UUID_SIZE]);
esp_err_t credentials_list(client_info_t clients[CLIENT_LIMIT], size_t *count);
esp_err_t credentials_revoke(const char *client_id);
bool credentials_authenticate(const char *credential);
// Called by the device's serialized registration path after physical confirmation.
esp_err_t credentials_register(const char *client_id, const char *kind, const char *name,
                               const char *credential);
