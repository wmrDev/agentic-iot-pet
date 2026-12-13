#include "display.h"

#include "freertos/queue.h"

static QueueHandle_t s_queue;

bool display_queue_init(void)
{
    s_queue = xQueueCreate(1, sizeof(display_frame_t));
    return s_queue != NULL;
}

void display_queue_deinit(void)
{
    vQueueDelete(s_queue);
    s_queue = NULL;
}

void display_publish(display_frame_t frame)
{
    if (s_queue) {
        xQueueOverwrite(s_queue, &frame);
    }
}

bool display_take(display_frame_t *frame, TickType_t timeout)
{
    return xQueueReceive(s_queue, frame, timeout) == pdPASS;
}

expression_t display_expression_at(const display_frame_t *frame, int64_t now_ms)
{
    return now_ms < frame->expires_at_ms ? frame->expression : EXPRESSION_IDLE;
}

// The blink sits at the end of each cycle so the face starts open after boot.
// Three steps keep the I2C traffic to three frames per blink.
#define BLINK_STEP_MS (DISPLAY_BLINK_MS / 3)
#define BLINK_START_MS (DISPLAY_BLINK_PERIOD_MS - DISPLAY_BLINK_MS)

int display_idle_openness_pct(int64_t now_ms)
{
    const int64_t phase = now_ms % DISPLAY_BLINK_PERIOD_MS;
    if (phase < BLINK_START_MS) {
        return 100;
    }
    return (phase - BLINK_START_MS) / BLINK_STEP_MS == 1 ? 10 : 55;
}

int64_t display_idle_openness_changes_in_ms(int64_t now_ms)
{
    const int64_t phase = now_ms % DISPLAY_BLINK_PERIOD_MS;
    if (phase < BLINK_START_MS) {
        return BLINK_START_MS - phase;
    }
    const int64_t step = (phase - BLINK_START_MS) / BLINK_STEP_MS;
    return BLINK_START_MS + (step + 1) * BLINK_STEP_MS - phase;
}
