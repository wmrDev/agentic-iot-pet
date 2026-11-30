#include "credentials.h"

#include <string.h>

#include "identity.h"
#include "mbedtls/constant_time.h"
#include "mbedtls/platform_util.h"
#include "mbedtls/sha256.h"
#include "nvs.h"

#define CREDENTIAL_NAMESPACE "pet_clients"
#define CREDENTIAL_KEY "clients"
#define CREDENTIAL_FORMAT 1

typedef struct {
    char id[PET_UUID_SIZE];
    char kind[8];
    char name[33];
    unsigned char hash[32];
} client_record_t;

typedef struct {
    uint32_t format;
    uint32_t count;
    client_record_t clients[CLIENT_LIMIT];
} registry_t;

static bool token_valid(const char *value)
{
    return value && strlen(value) == CREDENTIAL_LENGTH &&
           strspn(value, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-") ==
               CREDENTIAL_LENGTH &&
           strchr("AEIMQUYcgkosw048", value[CREDENTIAL_LENGTH - 1]) != NULL;
}

bool credentials_kind_valid(const char *kind)
{
    return kind && (strcmp(kind, "android") == 0 || strcmp(kind, "windows") == 0);
}

bool credentials_name_valid(const char *name)
{
    const size_t len = name ? strlen(name) : 0;
    return len && len <= 32 && name[0] != ' ' && name[len - 1] != ' ' &&
           strspn(name, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789 ._-") == len;
}

static esp_err_t read_registry(registry_t *registry)
{
    *registry = (registry_t){.format = CREDENTIAL_FORMAT};
    nvs_handle_t nvs;
    esp_err_t err = nvs_open_from_partition(PET_SECURE_NVS, CREDENTIAL_NAMESPACE, NVS_READONLY,
                                            &nvs);
    if (err == ESP_OK) {
        size_t len = sizeof(*registry);
        err = nvs_get_blob(nvs, CREDENTIAL_KEY, registry, &len);
        nvs_close(nvs);
        if (err == ESP_ERR_NVS_NOT_FOUND ||
            (err == ESP_OK && (len != sizeof(*registry) ||
                               registry->format != CREDENTIAL_FORMAT ||
                               registry->count > CLIENT_LIMIT))) {
            return ESP_ERR_INVALID_STATE;
        }
        for (size_t i = 0; err == ESP_OK && i < registry->count; ++i) {
            const client_record_t *record = &registry->clients[i];
            if (record->id[PET_UUID_SIZE - 1] || record->kind[sizeof(record->kind) - 1] ||
                record->name[sizeof(record->name) - 1] || !identity_uuid_valid(record->id) ||
                !credentials_kind_valid(record->kind) || !credentials_name_valid(record->name)) {
                return ESP_ERR_INVALID_STATE;
            }
        }
        return err;
    }
    return err == ESP_ERR_NVS_NOT_FOUND ? ESP_OK : err;
}

esp_err_t credentials_count(size_t *count)
{
    registry_t registry;
    const esp_err_t err = read_registry(&registry);
    *count = err == ESP_OK ? registry.count : 0;
    mbedtls_platform_zeroize(&registry, sizeof(registry));
    return err;
}

bool credentials_identify(const char *credential, char client_id[PET_UUID_SIZE])
{
    if (!token_valid(credential)) {
        return false;
    }
    unsigned char hash[32];
    registry_t registry;
    unsigned match = CLIENT_LIMIT;
    if (read_registry(&registry) == ESP_OK &&
        mbedtls_sha256((const unsigned char *)credential, CREDENTIAL_LENGTH, hash, 0) == 0) {
        for (size_t i = 0; i < CLIENT_LIMIT; ++i) {
            const unsigned equal =
                mbedtls_ct_memcmp(hash, registry.clients[i].hash, sizeof(hash)) == 0;
            if (equal & (i < registry.count)) {
                match = i;
            }
        }
    }
    if (match < CLIENT_LIMIT && client_id) {
        memcpy(client_id, registry.clients[match].id, PET_UUID_SIZE);
    }
    mbedtls_platform_zeroize(&registry, sizeof(registry));
    mbedtls_platform_zeroize(hash, sizeof(hash));
    return match < CLIENT_LIMIT;
}

bool credentials_authenticate(const char *credential)
{
    return credentials_identify(credential, NULL);
}

esp_err_t credentials_list(client_info_t clients[CLIENT_LIMIT], size_t *count)
{
    registry_t registry;
    const esp_err_t err = read_registry(&registry);
    *count = err == ESP_OK ? registry.count : 0;
    for (size_t i = 0; i < *count; ++i) {
        memcpy(clients[i].id, registry.clients[i].id, sizeof(clients[i].id));
        memcpy(clients[i].kind, registry.clients[i].kind, sizeof(clients[i].kind));
        memcpy(clients[i].name, registry.clients[i].name, sizeof(clients[i].name));
    }
    mbedtls_platform_zeroize(&registry, sizeof(registry));
    return err;
}

static esp_err_t write_registry(const registry_t *registry)
{
    nvs_handle_t nvs;
    esp_err_t err = nvs_open_from_partition(PET_SECURE_NVS, CREDENTIAL_NAMESPACE, NVS_READWRITE, &nvs);
    if (err == ESP_OK) {
        err = nvs_set_blob(nvs, CREDENTIAL_KEY, registry, sizeof(*registry));
        if (err == ESP_OK) {
            err = nvs_commit(nvs);
        }
        nvs_close(nvs);
    }
    return err;
}

esp_err_t credentials_clear(void)
{
    const registry_t empty = {.format = CREDENTIAL_FORMAT};
    return write_registry(&empty);
}

esp_err_t credentials_revoke(const char *client_id)
{
    registry_t registry;
    esp_err_t err = read_registry(&registry);
    if (err == ESP_OK) {
        err = ESP_ERR_NOT_FOUND;
        for (size_t i = 0; i < registry.count; ++i) {
            if (strcmp(registry.clients[i].id, client_id) == 0) {
                --registry.count;
                memmove(&registry.clients[i], &registry.clients[i + 1],
                        (registry.count - i) * sizeof(registry.clients[i]));
                memset(&registry.clients[registry.count], 0, sizeof(registry.clients[0]));
                err = write_registry(&registry);
                break;
            }
        }
    }
    mbedtls_platform_zeroize(&registry, sizeof(registry));
    return err;
}

esp_err_t credentials_register(const char *client_id, const char *kind, const char *name,
                               const char *credential)
{
    if (!identity_uuid_valid(client_id) || !credentials_kind_valid(kind) ||
        !credentials_name_valid(name) || !token_valid(credential)) {
        return ESP_ERR_INVALID_ARG;
    }

    registry_t registry;
    esp_err_t err = read_registry(&registry);
    if (err != ESP_OK) {
        goto done;
    }
    if (registry.count == CLIENT_LIMIT) {
        err = ESP_ERR_NO_MEM;
        goto done;
    }
    client_record_t *record = &registry.clients[registry.count];
    if (mbedtls_sha256((const unsigned char *)credential, CREDENTIAL_LENGTH, record->hash, 0) != 0) {
        err = ESP_FAIL;
        goto done;
    }
    unsigned duplicate = 0;
    for (size_t i = 0; i < registry.count; ++i) {
        duplicate |= memcmp(client_id, registry.clients[i].id, PET_UUID_SIZE) == 0;
        duplicate |= mbedtls_ct_memcmp(record->hash, registry.clients[i].hash,
                                       sizeof(record->hash)) == 0;
    }
    if (duplicate) {
        err = ESP_ERR_INVALID_STATE;
        goto done;
    }
    memcpy(record->id, client_id, sizeof(record->id));
    strcpy(record->kind, kind);
    strcpy(record->name, name);
    ++registry.count;

    err = write_registry(&registry);

done:
    mbedtls_platform_zeroize(&registry, sizeof(registry));
    return err;
}
