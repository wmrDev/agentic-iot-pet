#include "display.h"

#include <stdlib.h>
#include <string.h>

#include "driver/gpio.h"
#include "driver/i2c_master.h"
#include "esp_log.h"
#include "esp_rom_sys.h"
#include "esp_timer.h"
#include "freertos/task.h"
#include "sdkconfig.h"
#include "sensors.h"

#define OLED_WIDTH 128
#define OLED_PAGES 8
#define OLED_COL_OFFSET 2
#define I2C_TIMEOUT_MS 50
// While the bus fails, the driver busy-waits for I2C_TIMEOUT_MS on every attempt, so
// retrying often starves the lower-priority tasks. Retry once a second instead.
#define FAILED_RETRY_MS 1000

static const char *const TAG = "PET_OLED";
static uint8_t s_framebuffer[OLED_PAGES][OLED_WIDTH];
static int s_failed_step; // page * 2 + (0 = address command, 1 = pixel data) of the last failed transfer

static void pixel(int x, int y, bool on)
{
    const uint8_t bit = 1u << (y % 8);
    if (on) {
        s_framebuffer[y / 8][x] |= bit;
    } else {
        s_framebuffer[y / 8][x] &= ~bit;
    }
}

static void eye(int cx, int cy, int width, int height)
{
    const int radius = 10;
    for (int x = -width / 2; x < width / 2; ++x) {
        for (int y = -height / 2; y < height / 2; ++y) {
            const int dx = abs(x) - (width / 2 - radius);
            const int dy = abs(y) - (height / 2 - radius);
            if (dx <= 0 || dy <= 0 || dx * dx + dy * dy <= radius * radius) {
                pixel(cx + x, cy + y, true);
            }
        }
    }
}

// Frames adapted from docs/diseno/cara-mascota.html (V01). Only the idle face blinks;
// open_pct scales the eye height (100 = fully open).
static void draw(expression_t expression, int open_pct)
{
    memset(s_framebuffer, 0, sizeof(s_framebuffer));
    const int height = (expression == EXPRESSION_ALERT ? 44 : 28) * open_pct / 100;
    for (int cx = 40; cx <= 88; cx += 48) {
        eye(cx, 33, 28, height);
        if (expression == EXPRESSION_HAPPY) {
            for (int x = -13; x <= 13; ++x) {
                for (int y = 34 + x * x / 28; y <= 47; ++y) {
                    pixel(cx + x, y, false);
                }
            }
            const int cheek = cx == 40 ? 14 : 114;
            for (int x = -4; x <= 4; x += 4) {
                for (int i = 0; i < 4; ++i) {
                    pixel(cheek + x - i, 49 + i, true);
                }
            }
        } else if (expression == EXPRESSION_THINKING) {
            for (int x = -16; x <= 16; ++x) {
                const int brow = 13 + (16 + (cx == 40 ? x : -x)) / 10;
                for (int y = brow; y < brow + 3; ++y) {
                    pixel(cx + x, y, true);
                }
                for (int y = 19; y <= 20 + (brow - 13); ++y) {
                    pixel(cx + x, y, false);
                }
            }
        }
    }
    if (expression == EXPRESSION_ALERT) {
        for (int x = 63; x <= 65; ++x) {
            for (int y = 4; y <= 14; ++y) {
                pixel(x, y, true);
            }
            pixel(x, 19, true);
            pixel(x, 20, true);
        }
    }
}

// A reset in the middle of a transfer can leave the panel holding SDA low. Clock SCL up to
// nine times until it releases SDA, then send a STOP, before the I2C driver takes the pins.
static void release_stuck_bus(int sda, int scl)
{
    const gpio_config_t config = {
        .pin_bit_mask = (UINT64_C(1) << sda) | (UINT64_C(1) << scl),
        .mode = GPIO_MODE_INPUT_OUTPUT_OD,
        .pull_up_en = GPIO_PULLUP_ENABLE,
    };
    if (gpio_config(&config) != ESP_OK) {
        return;
    }
    gpio_set_level(sda, 1);
    gpio_set_level(scl, 1);
    esp_rom_delay_us(10);
    int pulses = 0;
    while (!gpio_get_level(sda) && pulses < 9) {
        gpio_set_level(scl, 0);
        esp_rom_delay_us(10);
        gpio_set_level(scl, 1);
        esp_rom_delay_us(10);
        ++pulses;
    }
    if (pulses > 0) {
        ESP_LOGW(TAG, "I2C bus was stuck: %d clock pulses sent, SDA is %s", pulses,
                 gpio_get_level(sda) ? "released" : "still low");
    }
    gpio_set_level(sda, 0);
    esp_rom_delay_us(10);
    gpio_set_level(scl, 1);
    esp_rom_delay_us(10);
    gpio_set_level(sda, 1);
    esp_rom_delay_us(10);
    gpio_reset_pin(sda);
    gpio_reset_pin(scl);
}

// SH1106 initialization and page addressing from diagnostics/h01/main/test_i2c_oled.c.
static esp_err_t init_panel(i2c_master_dev_handle_t dev)
{
    static const uint8_t init[] = {
        0x00, 0xAE, 0xD5, 0x80, 0xA8, 0x3F, 0xD3, 0x00, 0x40, 0xAD, 0x8B, 0xA1, 0xC8,
        0xDA, 0x12, 0x81, 0x80, 0xD9, 0x22, 0xDB, 0x35, 0xA4, 0xA6, 0xAF,
    };
    return i2c_master_transmit(dev, init, sizeof(init), I2C_TIMEOUT_MS);
}

static esp_err_t flush(i2c_master_dev_handle_t dev)
{
    uint8_t data[OLED_WIDTH + 1] = {0x40};
    for (int page = 0; page < OLED_PAGES; ++page) {
        const uint8_t address[] = {0x00, 0xB0 | page, OLED_COL_OFFSET, 0x10};
        esp_err_t err = i2c_master_transmit(dev, address, sizeof(address), I2C_TIMEOUT_MS);
        if (err != ESP_OK) {
            s_failed_step = page * 2;
            return err;
        }
        memcpy(data + 1, s_framebuffer[page], OLED_WIDTH);
        err = i2c_master_transmit(dev, data, sizeof(data), I2C_TIMEOUT_MS);
        if (err != ESP_OK) {
            s_failed_step = page * 2 + 1;
            return err;
        }
    }
    return ESP_OK;
}

static void oled_task(void *arg)
{
    const i2c_master_dev_handle_t dev = arg;
    display_frame_t frame = {0};
    int last = -1;
    int last_open = -1;
    bool failed = false;
    for (;;) {
        const int64_t now = esp_timer_get_time() / 1000;
        const expression_t expression = display_expression_at(&frame, now);
        const int open_pct = expression == EXPRESSION_IDLE ? display_idle_openness_pct(now) : 100;
        if ((int)expression != last || open_pct != last_open || failed) {
            draw(expression, open_pct);
            esp_err_t err = flush(dev);
            if (err == ESP_OK) {
                last = expression;
                last_open = open_pct;
            } else if (!failed) {
                ESP_LOGW(TAG, "OLED write failed: %s (page %d, %s)", esp_err_to_name(err),
                         s_failed_step / 2, s_failed_step % 2 ? "data" : "address");
            }
            failed = err != ESP_OK;
        }
        int64_t remaining = frame.expires_at_ms - esp_timer_get_time() / 1000;
        TickType_t wait;
        if (expression == EXPRESSION_IDLE) {
            wait = pdMS_TO_TICKS(display_idle_openness_changes_in_ms(now)) + 1;
        } else {
            wait = remaining > 0 ? pdMS_TO_TICKS(remaining) + 1 : 0;
        }
        if (failed && wait > pdMS_TO_TICKS(FAILED_RETRY_MS)) {
            wait = pdMS_TO_TICKS(FAILED_RETRY_MS);
        }
        display_take(&frame, wait);
    }
}

void oled_start(void)
{
    const int sda = CONFIG_PET_OLED_SDA_GPIO;
    const int scl = CONFIG_PET_OLED_SCL_GPIO;
    if (sda < 0 || scl < 0 ||
        !sensors_pin_usable(sda, "OLED SDA") || !sensors_pin_usable(scl, "OLED SCL")) {
        return;
    }
    release_stuck_bus(sda, scl);
    const i2c_master_bus_config_t bus_config = {
        .i2c_port = -1,
        .sda_io_num = sda,
        .scl_io_num = scl,
        .clk_source = I2C_CLK_SRC_DEFAULT,
        .glitch_ignore_cnt = 7,
        .flags.enable_internal_pullup = true,
    };
    const i2c_device_config_t panel = {
        .dev_addr_length = I2C_ADDR_BIT_LEN_7,
        .device_address = 0x3C,
        // 100 kHz instead of 400 kHz: the bench wiring is long and tangled, and a flip of the
        // frame at 100 kHz still takes about 100 ms, enough for a blink every 3.2 s.
        .scl_speed_hz = 100000,
    };
    i2c_master_bus_handle_t bus = NULL;
    i2c_master_dev_handle_t dev = NULL;
    esp_err_t err = i2c_new_master_bus(&bus_config, &bus);
    if (err == ESP_OK) {
        err = i2c_master_bus_add_device(bus, &panel, &dev);
    }
    if (err == ESP_OK) {
        err = init_panel(dev);
    }
    if (err == ESP_OK && display_queue_init()) {
        if (xTaskCreate(oled_task, "pet_oled", 4096, dev, 2, NULL) == pdPASS) {
            return;
        }
        display_queue_deinit();
    }
    if (dev) {
        i2c_master_bus_rm_device(dev);
    }
    if (bus) {
        i2c_del_master_bus(bus);
    }
    ESP_LOGW(TAG, "Could not start OLED: %s", esp_err_to_name(err == ESP_OK ? ESP_ERR_NO_MEM : err));
}
