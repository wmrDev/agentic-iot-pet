#pragma once

#include "telemetry.h"

#define EVENT_PAGE_LIMIT 32
#define EVENT_QUERY_SIZE 70
#define EVENT_REPLY_SIZE 4097

typedef struct {
    telemetry_event_t events[EVENT_PAGE_LIMIT];
    size_t count;
    uint32_t last_sequence;
    bool gap;
} event_page_t;

// Attach the boot's initialized ring before the first event. The ring must outlive readers.
void events_attach(telemetry_t *telemetry);
void events_record(int64_t uptime_ms, telemetry_event_kind_t kind, uint32_t value);
// A null query means the first read. Return an HTTP status.
int events_read(const char *boot_id, const char *query, event_page_t *page);
bool events_format(const char *boot_id, const event_page_t *page, char reply[EVENT_REPLY_SIZE]);
