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
bool display_available(void);
void display_publish(display_frame_t frame);
bool display_take(display_frame_t *frame, TickType_t timeout);
expression_t display_expression_at(const display_frame_t *frame, int64_t now_ms);
void oled_start(void);
