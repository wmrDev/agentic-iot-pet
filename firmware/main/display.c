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

bool display_available(void)
{
    return s_queue != NULL;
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
