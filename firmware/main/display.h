#pragma once

#include <stdbool.h>
#include <stdint.h>

#include "freertos/FreeRTOS.h"

typedef enum {
    EXPRESSION_IDLE,
    EXPRESSION_HAPPY,
    EXPRESSION_THINKING,
    EXPRESSION_ALERT,
} expression_t;

typedef struct {
    expression_t expression;
    int64_t expires_at_ms;
} display_frame_t;

bool display_queue_init(void);
void display_queue_deinit(void);
void display_publish(display_frame_t frame);
bool display_take(display_frame_t *frame, TickType_t timeout);
expression_t display_expression_at(const display_frame_t *frame, int64_t now_ms);

// Blink of the idle face (V01 "Normal": one 180 ms blink every 3 200 ms, at the end of the cycle).
#define DISPLAY_BLINK_PERIOD_MS 3200
#define DISPLAY_BLINK_MS 180

// How open the eyes are at now_ms, in percent (100 = fully open).
int display_idle_openness_pct(int64_t now_ms);
// Milliseconds until display_idle_openness_pct next changes; always greater than zero.
int64_t display_idle_openness_changes_in_ms(int64_t now_ms);
void oled_start(void);
