#pragma once

#include <stdbool.h>
#include <stdint.h>

#include "esp_err.h"

#define NET_HOST_SIZE 16

esp_err_t net_start(void);
bool net_host(char host[NET_HOST_SIZE]);
bool net_profile_valid(const char *ssid, const char *password);
esp_err_t net_provision(const char *ssid, const char *password, int64_t deadline_us,
                        char host[NET_HOST_SIZE]);
