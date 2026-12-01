#include "identity.h"

#include <stdio.h>
#include <string.h>

#include "credentials.h"
#include "esp_log.h"
#include "esp_random.h"
#include "mbedtls/ecp.h"
#include "mbedtls/pk.h"
#include "mbedtls/platform_util.h"
#include "mbedtls/sha256.h"
#include "mbedtls/x509_crt.h"
#include "nvs.h"

#define IDENTITY_NAMESPACE "pet_identity"
#define IDENTITY_KEY "identity"
#define IDENTITY_FORMAT 1

typedef struct {
    uint32_t format;
    uint16_t key_len;
    uint16_t cert_len;
    char device_id[PET_UUID_SIZE];
    uint8_t key[256];
    uint8_t cert[640];
} stored_identity_t;

static stored_identity_t s_stored;
static device_identity_t s_identity;
static const char *const TAG = "IDENTITY";
static const char HEX[] = "0123456789abcdef";

esp_err_t identity_spki_fingerprint(const uint8_t *der, size_t len, char out[PET_FINGERPRINT_SIZE])
{
    uint8_t hash[32];
    if (mbedtls_sha256(der, len, hash, 0) != 0) {
        return ESP_FAIL;
    }
    for (size_t i = 0; i < sizeof(hash); ++i) {
        out[2 * i] = HEX[hash[i] >> 4];
        out[2 * i + 1] = HEX[hash[i] & 15];
    }
    out[64] = '\0';
    return ESP_OK;
}

bool identity_uuid_valid(const char *id)
{
    if (!id || strlen(id) != PET_UUID_SIZE - 1) {
        return false;
    }
    for (size_t i = 0; i < PET_UUID_SIZE - 1; ++i) {
        const bool hyphen = i == 8 || i == 13 || i == 18 || i == 23;
        if (hyphen ? id[i] != '-' : strchr(HEX, id[i]) == NULL) {
            return false;
        }
    }
    return true;
}

void identity_generate_uuid(char id[PET_UUID_SIZE])
{
    uint8_t bytes[16];
    esp_fill_random(bytes, sizeof(bytes));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    size_t pos = 0;
    for (size_t i = 0; i < sizeof(bytes); ++i) {
        if (i == 4 || i == 6 || i == 8 || i == 10) {
            id[pos++] = '-';
        }
        id[pos++] = HEX[bytes[i] >> 4];
        id[pos++] = HEX[bytes[i] & 15];
    }
    id[pos] = '\0';
}

static int hardware_random(void *ctx, unsigned char *out, size_t len)
{
    (void)ctx;
    esp_fill_random(out, len);
    return 0;
}

static uint16_t compact_der(uint8_t *buffer, size_t capacity, int length)
{
    if (length <= 0 || (size_t)length > capacity) {
        return 0;
    }
    memmove(buffer, buffer + capacity - length, length);
    mbedtls_platform_zeroize(buffer + length, capacity - length);
    return (uint16_t)length;
}

static esp_err_t generate_identity(void)
{
    mbedtls_pk_context key;
    mbedtls_x509write_cert writer;
    mbedtls_pk_init(&key);
    mbedtls_x509write_crt_init(&writer);

    uint8_t serial[16];
    esp_fill_random(serial, sizeof(serial));
    serial[0] = (serial[0] & 0x7f) | 1;
    const char *name = "CN=Pet ESP32-S3";
    esp_err_t err = ESP_FAIL;
    if (mbedtls_pk_setup(&key, mbedtls_pk_info_from_type(MBEDTLS_PK_ECKEY)) != 0 ||
        mbedtls_ecp_gen_key(MBEDTLS_ECP_DP_SECP256R1, mbedtls_pk_ec(key),
                            hardware_random, NULL) != 0) {
        goto done;
    }
    mbedtls_x509write_crt_set_subject_key(&writer, &key);
    mbedtls_x509write_crt_set_issuer_key(&writer, &key);
    mbedtls_x509write_crt_set_version(&writer, MBEDTLS_X509_CRT_VERSION_3);
    mbedtls_x509write_crt_set_md_alg(&writer, MBEDTLS_MD_SHA256);
    // Peer identity is pinned by SPKI, including before the device has a clock.
    if (mbedtls_x509write_crt_set_subject_name(&writer, name) != 0 ||
        mbedtls_x509write_crt_set_issuer_name(&writer, name) != 0 ||
        mbedtls_x509write_crt_set_serial_raw(&writer, serial, sizeof(serial)) != 0 ||
        mbedtls_x509write_crt_set_validity(&writer, "20200101000000", "20991231235959") != 0 ||
        mbedtls_x509write_crt_set_basic_constraints(&writer, 0, -1) != 0 ||
        mbedtls_x509write_crt_set_key_usage(&writer, MBEDTLS_X509_KU_DIGITAL_SIGNATURE) != 0) {
        goto done;
    }

    int length = mbedtls_pk_write_key_der(&key, s_stored.key, sizeof(s_stored.key));
    s_stored.key_len = compact_der(s_stored.key, sizeof(s_stored.key), length);
    length = mbedtls_x509write_crt_der(&writer, s_stored.cert, sizeof(s_stored.cert),
                                      hardware_random, NULL);
    s_stored.cert_len = compact_der(s_stored.cert, sizeof(s_stored.cert), length);
    if (s_stored.key_len && s_stored.cert_len) {
        s_stored.format = IDENTITY_FORMAT;
        identity_generate_uuid(s_stored.device_id);
        err = ESP_OK;
    }

done:
    mbedtls_x509write_crt_free(&writer);
    mbedtls_pk_free(&key);
    return err;
}

static esp_err_t read_fingerprint(void)
{
    if (s_stored.format != IDENTITY_FORMAT ||
        !s_stored.key_len || s_stored.key_len > sizeof(s_stored.key) ||
        !s_stored.cert_len || s_stored.cert_len > sizeof(s_stored.cert) ||
        s_stored.device_id[36] != '\0' || !identity_uuid_valid(s_stored.device_id)) {
        return ESP_ERR_INVALID_STATE;
    }

    mbedtls_x509_crt cert;
    mbedtls_pk_context key;
    mbedtls_x509_crt_init(&cert);
    mbedtls_pk_init(&key);
    esp_err_t err = ESP_ERR_INVALID_STATE;
    if (mbedtls_x509_crt_parse_der(&cert, s_stored.cert, s_stored.cert_len) == 0 &&
        mbedtls_pk_parse_key(&key, s_stored.key, s_stored.key_len, NULL, 0,
                             hardware_random, NULL) == 0 &&
        mbedtls_pk_get_type(&cert.pk) == MBEDTLS_PK_ECKEY &&
        mbedtls_pk_get_bitlen(&cert.pk) == 256 &&
        mbedtls_pk_check_pair(&cert.pk, &key, hardware_random, NULL) == 0) {
        err = identity_spki_fingerprint(cert.pk_raw.p, cert.pk_raw.len, s_identity.fingerprint);
    }
    mbedtls_pk_free(&key);
    mbedtls_x509_crt_free(&cert);
    return err;
}

esp_err_t identity_load(const device_identity_t **out)
{
    *out = NULL;
    nvs_handle_t nvs;
    esp_err_t err = nvs_open_from_partition(PET_SECURE_NVS, IDENTITY_NAMESPACE, NVS_READONLY,
                                            &nvs);
    if (err == ESP_OK) {
        size_t len = sizeof(s_stored);
        err = nvs_get_blob(nvs, IDENTITY_KEY, &s_stored, &len);
        nvs_close(nvs);
        if (err == ESP_OK && len != sizeof(s_stored)) {
            err = ESP_ERR_INVALID_STATE;
        }
    }
    const bool missing_identity = err == ESP_ERR_NVS_NOT_FOUND;
    if (missing_identity) {
        err = generate_identity();
    }
    if (err == ESP_OK) {
        err = read_fingerprint();
    }
    if (err == ESP_OK && missing_identity) {
        // Invalidate old trust before publishing the new identity, even after a reboot.
        err = credentials_clear();
    }
    if (err == ESP_OK && missing_identity) {
        ESP_LOGW(TAG, "Identity missing; client registry cleared");
        err = nvs_open_from_partition(PET_SECURE_NVS, IDENTITY_NAMESPACE, NVS_READWRITE, &nvs);
        if (err == ESP_OK) {
            err = nvs_set_blob(nvs, IDENTITY_KEY, &s_stored, sizeof(s_stored));
            if (err == ESP_OK) {
                err = nvs_commit(nvs);
            }
            nvs_close(nvs);
        }
    }
    if (err != ESP_OK) {
        mbedtls_platform_zeroize(&s_stored, sizeof(s_stored));
        return err;
    }

    memcpy(s_identity.device_id, s_stored.device_id, sizeof(s_identity.device_id));
    identity_generate_uuid(s_identity.boot_id);
    s_identity.certificate = s_stored.cert;
    s_identity.certificate_len = s_stored.cert_len;
    s_identity.private_key = s_stored.key;
    s_identity.private_key_len = s_stored.key_len;
    *out = &s_identity;
    return ESP_OK;
}
