#include "net.h"

#include <string.h>

#include "esp_event.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/event_groups.h"
#include "freertos/semphr.h"
#include "identity.h"
#include "mbedtls/platform_util.h"
#include "nvs.h"

#define WIFI_NAMESPACE "pet_wifi"
#define WIFI_PROFILE_KEY "profile"
#define HAVE_IP BIT0
#define FIRST_RETRY_US 500000
#define MAX_RETRY_US 30000000
#define JOIN_TIMEOUT_US 20000000

typedef struct {
    char ssid[33];
    char password[64];
} wifi_profile_t;

static SemaphoreHandle_t s_lock;
static EventGroupHandle_t s_events;
static esp_timer_handle_t s_retry;
static esp_netif_t *s_sta;
static esp_ip4_addr_t s_ip;
static bool s_configured;
static bool s_driver_started;
static bool s_start_event_seen;
static bool s_waiting_for_stop;
static bool s_associated;
static uint32_t s_backoff_us = FIRST_RETRY_US;

bool net_profile_valid(const char *ssid, const char *password)
{
    const size_t ssid_len = strnlen(ssid, sizeof(((wifi_profile_t *)0)->ssid));
    const size_t pass_len = strnlen(password, sizeof(((wifi_profile_t *)0)->password));
    if (ssid_len == 0 || ssid_len > 32 || pass_len < 8 || pass_len > 63) {
        return false;
    }
    for (size_t i = 0; i < pass_len; ++i) {
        if (password[i] < 0x20 || password[i] > 0x7e) {
            return false;
        }
    }
    return true;
}

static esp_err_t read_profile(wifi_profile_t *profile, bool *found)
{
    *found = false;
    nvs_handle_t nvs;
    esp_err_t err = nvs_open_from_partition(PET_SECURE_NVS, WIFI_NAMESPACE, NVS_READONLY, &nvs);
    if (err == ESP_OK) {
        size_t len = sizeof(*profile);
        err = nvs_get_blob(nvs, WIFI_PROFILE_KEY, profile, &len);
        nvs_close(nvs);
        if (err == ESP_ERR_NVS_INVALID_LENGTH || err == ESP_ERR_NVS_TYPE_MISMATCH ||
            (err == ESP_OK && (len != sizeof(*profile) ||
                               !net_profile_valid(profile->ssid, profile->password)))) {
            ESP_LOGW("PET_NET", "Ignoring a malformed saved Wi-Fi profile");
            return ESP_OK;
        }
        *found = err == ESP_OK;
    }
    return err == ESP_ERR_NVS_NOT_FOUND ? ESP_OK : err;
}

static esp_err_t save_profile(const wifi_profile_t *profile)
{
    nvs_handle_t nvs;
    esp_err_t err = nvs_open_from_partition(PET_SECURE_NVS, WIFI_NAMESPACE, NVS_READWRITE, &nvs);
    if (err == ESP_OK) {
        err = nvs_set_blob(nvs, WIFI_PROFILE_KEY, profile, sizeof(*profile));
        if (err == ESP_OK) {
            err = nvs_commit(nvs);
        }
        nvs_close(nvs);
    }
    return err;
}

static void clear_ip(void)
{
    s_ip.addr = 0;
    xEventGroupClearBits(s_events, HAVE_IP);
}

static void schedule_retry(void)
{
    if (esp_timer_start_once(s_retry, s_backoff_us) == ESP_OK && s_backoff_us < MAX_RETRY_US) {
        const uint32_t doubled = 2 * s_backoff_us;
        s_backoff_us = doubled < MAX_RETRY_US ? doubled : MAX_RETRY_US;
    }
}

static void retry_connect(void *arg)
{
    (void)arg;
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (s_start_event_seen && s_configured && !s_associated && esp_wifi_connect() != ESP_OK) {
        schedule_retry();
    }
    xSemaphoreGive(s_lock);
}

static void on_network_event(void *arg, esp_event_base_t base, int32_t id, void *data)
{
    (void)arg;
    xSemaphoreTake(s_lock, portMAX_DELAY);
    if (base == WIFI_EVENT) {
        if (id == WIFI_EVENT_STA_STOP) {
            s_waiting_for_stop = false;
            s_start_event_seen = false;
            s_associated = false;
            clear_ip();
        } else if (id == WIFI_EVENT_STA_START && !s_waiting_for_stop) {
            s_start_event_seen = true;
            if (s_configured) {
                schedule_retry();
            }
        } else if (id == WIFI_EVENT_STA_CONNECTED && s_start_event_seen) {
            s_associated = true;
        } else if (id == WIFI_EVENT_STA_DISCONNECTED && s_start_event_seen) {
            s_associated = false;
            clear_ip();
            if (s_configured) {
                schedule_retry();
            }
        }
    } else if (id == IP_EVENT_STA_GOT_IP && s_associated) {
        const ip_event_got_ip_t *event = data;
        if (event->esp_netif == s_sta && event->ip_info.ip.addr) {
            s_ip = event->ip_info.ip;
            s_backoff_us = FIRST_RETRY_US;
            xEventGroupSetBits(s_events, HAVE_IP);
        }
    } else if (id == IP_EVENT_STA_LOST_IP) {
        clear_ip();
    }
    xSemaphoreGive(s_lock);
}

// Call with s_lock held. Ignore stale link events until the new STA start.
static esp_err_t start_profile(const wifi_profile_t *profile)
{
    esp_timer_stop(s_retry);
    clear_ip();
    s_associated = false;
    s_start_event_seen = false;
    s_backoff_us = FIRST_RETRY_US;
    if (s_driver_started) {
        const esp_err_t err = esp_wifi_stop();
        if (err != ESP_OK) {
            return err;
        }
        s_driver_started = false;
        s_waiting_for_stop = true;
    }

    s_configured = profile != NULL;
    if (profile) {
        wifi_config_t config = {0};
        memcpy(config.sta.ssid, profile->ssid, strlen(profile->ssid));
        memcpy(config.sta.password, profile->password, strlen(profile->password));
        config.sta.threshold.authmode = WIFI_AUTH_WPA2_PSK;
        const esp_err_t err = esp_wifi_set_config(WIFI_IF_STA, &config);
        mbedtls_platform_zeroize(&config, sizeof(config));
        if (err != ESP_OK) {
            return err;
        }
    }
    const esp_err_t err = esp_wifi_start();
    s_driver_started = err == ESP_OK;
    return err;
}

esp_err_t net_start(void)
{
    s_lock = xSemaphoreCreateMutex();
    s_events = xEventGroupCreate();
    if (!s_lock || !s_events) {
        return ESP_ERR_NO_MEM;
    }
    const esp_timer_create_args_t retry = {.callback = retry_connect, .name = "wifi_retry"};
    esp_err_t err = esp_timer_create(&retry, &s_retry);
    if (err == ESP_OK) {
        err = esp_netif_init();
    }
    if (err == ESP_OK) {
        err = esp_event_loop_create_default();
    }
    if (err != ESP_OK) {
        return err;
    }
    s_sta = esp_netif_create_default_wifi_sta();
    if (!s_sta) {
        return ESP_ERR_NO_MEM;
    }
    wifi_init_config_t init = WIFI_INIT_CONFIG_DEFAULT();
    init.nvs_enable = false;
    err = esp_wifi_init(&init);
    if (err == ESP_OK) {
        err = esp_wifi_set_storage(WIFI_STORAGE_RAM);
    }
    if (err == ESP_OK) {
        err = esp_wifi_set_mode(WIFI_MODE_STA);
    }
    if (err == ESP_OK) {
        err = esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, on_network_event, NULL);
    }
    if (err == ESP_OK) {
        err = esp_event_handler_register(IP_EVENT, ESP_EVENT_ANY_ID, on_network_event, NULL);
    }
    if (err != ESP_OK) {
        return err;
    }

    wifi_profile_t saved;
    bool found;
    err = read_profile(&saved, &found);
    if (err == ESP_OK) {
        xSemaphoreTake(s_lock, portMAX_DELAY);
        err = start_profile(found ? &saved : NULL);
        xSemaphoreGive(s_lock);
    }
    mbedtls_platform_zeroize(&saved, sizeof(saved));
    return err;
}

bool net_host(char host[NET_HOST_SIZE])
{
    xSemaphoreTake(s_lock, portMAX_DELAY);
    const bool online = s_ip.addr && esp_ip4addr_ntoa(&s_ip, host, NET_HOST_SIZE);
    xSemaphoreGive(s_lock);
    if (!online) {
        host[0] = '\0';
    }
    return online;
}

esp_err_t net_provision(const char *ssid, const char *password, int64_t deadline_us,
                        char host[NET_HOST_SIZE])
{
    if (!net_profile_valid(ssid, password) || esp_timer_get_time() >= deadline_us) {
        return ESP_ERR_INVALID_ARG;
    }
    wifi_profile_t previous;
    bool found;
    esp_err_t err = read_profile(&previous, &found);
    if (err != ESP_OK) {
        mbedtls_platform_zeroize(&previous, sizeof(previous));
        return err;
    }
    if (found && strcmp(previous.ssid, ssid) == 0 && strcmp(previous.password, password) == 0 &&
        net_host(host)) {
        mbedtls_platform_zeroize(&previous, sizeof(previous));
        return ESP_OK;
    }

    wifi_profile_t candidate = {0};
    strcpy(candidate.ssid, ssid);
    strcpy(candidate.password, password);
    xSemaphoreTake(s_lock, portMAX_DELAY);
    err = start_profile(&candidate);
    xSemaphoreGive(s_lock);
    if (err == ESP_OK) {
        const int64_t now = esp_timer_get_time();
        const int64_t until = now + JOIN_TIMEOUT_US < deadline_us ? now + JOIN_TIMEOUT_US : deadline_us;
        if (now < until) {
            const TickType_t wait = pdMS_TO_TICKS((until - now) / 1000) + 1;
            xEventGroupWaitBits(s_events, HAVE_IP, pdFALSE, pdFALSE, wait);
        }
        xSemaphoreTake(s_lock, portMAX_DELAY);
        if (esp_timer_get_time() < deadline_us && s_ip.addr &&
            esp_ip4addr_ntoa(&s_ip, host, NET_HOST_SIZE)) {
            err = save_profile(&candidate);
        } else {
            err = ESP_ERR_TIMEOUT;
        }
        xSemaphoreGive(s_lock);
    }
    if (err != ESP_OK) {
        xSemaphoreTake(s_lock, portMAX_DELAY);
        const esp_err_t restored = start_profile(found ? &previous : NULL);
        xSemaphoreGive(s_lock);
        if (restored != ESP_OK) {
            ESP_LOGW("PET_NET", "Could not restore the last Wi-Fi profile");
        }
    }
    mbedtls_platform_zeroize(&candidate, sizeof(candidate));
    mbedtls_platform_zeroize(&previous, sizeof(previous));
    return err;
}
