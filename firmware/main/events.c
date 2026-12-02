#include "events.h"

#include <inttypes.h>
#include <stdio.h>
#include <string.h>

#include "freertos/FreeRTOS.h"
#include "identity.h"

static portMUX_TYPE s_lock = portMUX_INITIALIZER_UNLOCKED;
static telemetry_t *s_telemetry;

void events_attach(telemetry_t *telemetry)
{
    portENTER_CRITICAL(&s_lock);
    s_telemetry = telemetry;
    portEXIT_CRITICAL(&s_lock);
}

void events_record(int64_t uptime_ms, telemetry_event_kind_t kind, uint32_t value)
{
    portENTER_CRITICAL(&s_lock);
    if (s_telemetry) {
        telemetry_add_event(s_telemetry, uptime_ms, kind, value);
    }
    portEXIT_CRITICAL(&s_lock);
}

static bool parse_query(const char *query, char boot[PET_UUID_SIZE], uint32_t *after)
{
    bool have_boot = false;
    bool have_sequence = false;
    for (const char *part = query; part;) {
        const char *separator = strchr(part, '&');
        const size_t len = separator ? (size_t)(separator - part) : strlen(part);
        if (!have_boot && len == 8 + PET_UUID_SIZE - 1 && strncmp(part, "boot_id=", 8) == 0) {
            memcpy(boot, part + 8, PET_UUID_SIZE - 1);
            boot[PET_UUID_SIZE - 1] = '\0';
            if (!identity_uuid_valid(boot)) {
                return false;
            }
            have_boot = true;
        } else if (!have_sequence && len > 14 && len <= 24 && strncmp(part, "last_sequence=", 14) == 0) {
            if (part[14] == '0' && len != 15) {
                return false;
            }
            uint64_t value = 0;
            for (size_t i = 14; i < len; ++i) {
                if (part[i] < '0' || part[i] > '9') {
                    return false;
                }
                value = value * 10 + (unsigned)(part[i] - '0');
            }
            if (value > UINT32_MAX) {
                return false;
            }
            *after = (uint32_t)value;
            have_sequence = true;
        } else {
            return false;
        }
        part = separator ? separator + 1 : NULL;
    }
    return have_boot && have_sequence;
}

int events_read(const char *boot_id, const char *query, event_page_t *page)
{
    uint32_t after = 0;
    if (query) {
        char boot[PET_UUID_SIZE];
        if (!parse_query(query, boot, &after)) {
            return 400;
        }
        if (strcmp(boot, boot_id) != 0) {
            return 409;
        }
    }
    page->count = 0;
    page->gap = false;
    page->last_sequence = after;
    portENTER_CRITICAL(&s_lock);
    const bool valid = s_telemetry ? telemetry_event_cursor_valid(s_telemetry, after) : after == 0;
    if (valid && s_telemetry) {
        page->count = telemetry_read_events(s_telemetry, after, page->events, EVENT_PAGE_LIMIT, &page->gap);
    }
    portEXIT_CRITICAL(&s_lock);
    if (page->count) {
        page->last_sequence = page->events[page->count - 1].seq;
    }
    return valid ? 200 : 400;
}

bool events_format(const char *boot_id, const event_page_t *page, char reply[EVENT_REPLY_SIZE])
{
    static const char *const kinds[] = {
        [TELEMETRY_EVENT_TOUCH] = "touch",
        [TELEMETRY_EVENT_SOUND_REACTION] = "sound_reaction",
        [TELEMETRY_EVENT_STUDY_CHANGED] = "study_changed",
        [TELEMETRY_EVENT_CONFIRMATION] = "confirmation",
        [TELEMETRY_EVENT_CONFIG_CHANGED] = "config_changed",
        [TELEMETRY_EVENT_ALERT_CHANGED] = "alert_changed",
    };
    static const char prefix[] = "{\"version\":1,\"events\":[";
    memcpy(reply, prefix, sizeof(prefix));
    size_t used = sizeof(prefix) - 1;
    for (size_t i = 0; i < page->count; ++i) {
        const telemetry_event_t *event = &page->events[i];
        if (event->kind >= sizeof(kinds) / sizeof(kinds[0]) || !kinds[event->kind]) {
            return false;
        }
        int n = snprintf(reply + used, EVENT_REPLY_SIZE - used,
                         "%s{\"sequence\":%" PRIu32 ",\"uptime_ms\":%" PRId64
                         ",\"kind\":\"%s\",\"value\":%" PRIu32 "}",
                         i ? "," : "", event->seq, event->uptime_ms, kinds[event->kind], event->value);
        if (n < 0 || (size_t)n >= EVENT_REPLY_SIZE - used) {
            return false;
        }
        used += (size_t)n;
    }
    int n = snprintf(reply + used, EVENT_REPLY_SIZE - used,
                     "],\"next_cursor\":{\"boot_id\":\"%s\",\"last_sequence\":%" PRIu32 "},\"gap\":%s}",
                     boot_id, page->last_sequence, page->gap ? "true" : "false");
    return n >= 0 && (size_t)n < EVENT_REPLY_SIZE - used;
}
