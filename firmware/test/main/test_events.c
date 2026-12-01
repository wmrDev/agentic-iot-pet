#include "events.h"
#include "identity.h"
#include "unity.h"
#include <string.h>

#define BOOT "11111111-1111-4111-8111-111111111111"
#define NEW_BOOT "22222222-2222-4222-8222-222222222222"

static telemetry_t telemetry;

static void populate(uint32_t count)
{
    telemetry_init(&telemetry);
    events_attach(&telemetry);
    for (uint32_t n = 1; n <= count; ++n) {
        events_record(n, TELEMETRY_EVENT_TOUCH, n);
    }
}

static void test_events_pagination(void)
{
    populate(33);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, NULL, &page));
    TEST_ASSERT_EQUAL_UINT32(32, page.count);
    TEST_ASSERT_EQUAL_UINT32(1, page.events[0].seq);
    TEST_ASSERT_EQUAL_UINT32(32, page.last_sequence);
    TEST_ASSERT_FALSE(page.gap);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "last_sequence=32&boot_id=" BOOT, &page));
    TEST_ASSERT_EQUAL_UINT32(1, page.count);
    TEST_ASSERT_EQUAL_UINT32(33, page.events[0].seq);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=33", &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
    TEST_ASSERT_EQUAL_UINT32(33, page.last_sequence);
}

static void test_events_gap(void)
{
    populate(66);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=1", &page));
    TEST_ASSERT_TRUE(page.gap);
    TEST_ASSERT_EQUAL_UINT32(3, page.events[0].seq);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=2", &page));
    TEST_ASSERT_FALSE(page.gap);
}

static void test_events_new_boot_rejects_old_cursor(void)
{
    populate(0);
    event_page_t page;
    TEST_ASSERT_EQUAL(409, events_read(NEW_BOOT, "boot_id=" BOOT "&last_sequence=0", &page));
    TEST_ASSERT_EQUAL(200, events_read(NEW_BOOT, NULL, &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
    TEST_ASSERT_EQUAL_UINT32(0, page.last_sequence);
}

static void test_events_validate_the_entire_cursor(void)
{
    populate(66);
    event_page_t page;
    const char *invalid[] = {
        "", "boot_id=" BOOT, "last_sequence=0", "boot_id=" BOOT "&last_sequence=00",
        "boot_id=" BOOT "&last_sequence=67", "boot_id=" BOOT "&last_sequence=4294967296",
        "boot_id=" BOOT "&last_sequence=0&last_sequence=1",
        "boot_id=" BOOT "&last_sequence=0&", "boot_id=" BOOT "&last_sequence=-1",
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); ++i) {
        TEST_ASSERT_EQUAL_MESSAGE(400, events_read(BOOT, invalid[i], &page), invalid[i]);
    }
}

static void test_events_sequence_does_not_wrap(void)
{
    populate(0);
    telemetry.event_next_seq = UINT32_MAX;
    events_record(1, TELEMETRY_EVENT_TOUCH, 1);
    events_record(2, TELEMETRY_EVENT_TOUCH, 2);
    event_page_t page;
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=4294967294", &page));
    TEST_ASSERT_EQUAL_UINT32(1, page.count);
    TEST_ASSERT_EQUAL_UINT32(UINT32_MAX, page.events[0].seq);
    TEST_ASSERT_EQUAL_UINT32(1, page.events[0].value);
    TEST_ASSERT_EQUAL(200, events_read(BOOT, "boot_id=" BOOT "&last_sequence=4294967295", &page));
    TEST_ASSERT_EQUAL_UINT32(0, page.count);
}

void run_events_tests(void)
{
    UNITY_BEGIN();
    RUN_TEST(test_events_pagination);
    RUN_TEST(test_events_gap);
    RUN_TEST(test_events_new_boot_rejects_old_cursor);
    RUN_TEST(test_events_validate_the_entire_cursor);
    RUN_TEST(test_events_sequence_does_not_wrap);
    UNITY_END();
}
