import json
import unittest
from pathlib import Path


class SyncContractExamples(unittest.TestCase):
    def example(self, name):
        path = Path("contracts/examples") / f"sync-{name}.json"
        self.assertTrue(path.is_file(), f"Missing fixture: {path}")
        return json.loads(path.read_text(encoding="utf-8"))

    def valid_page(self, page, boot, after):
        events = page["events"]
        sequences = [event["sequence"] for event in events]
        expected = range(sequences[0], sequences[-1] + 1) if sequences else ()
        return (
            len(events) <= 32
            and sequences == list(expected)
            and all(event["sequence"] > after for event in events)
            and page["gap"] is bool(sequences and sequences[0] > after + 1)
            and page["next_cursor"] == {
                "boot_id": boot, "last_sequence": sequences[-1] if sequences else after
            }
        )

    def test_replay_and_wrong_boot(self):
        page = self.example("events-page")
        boot = page["next_cursor"]["boot_id"]
        self.assertTrue(self.valid_page(page, boot, 5))
        rows = {(boot, event["sequence"]) for attempt in (page, page) for event in attempt["events"]}
        self.assertEqual(len(rows), len(page["events"]))
        self.assertFalse(self.valid_page(self.example("invalid-events-boot"), boot, 5))

    def test_gap(self):
        page = self.example("events-gap")
        boot = page["next_cursor"]["boot_id"]
        self.assertTrue(self.valid_page(page, boot, 5))
        self.assertGreater(page["events"][0]["sequence"], 6)
        self.assertIs(page["gap"], True)

    def test_delete_and_ack(self):
        batch = self.example("replica-batch")
        ack = self.example("replica-ack")
        records = batch["records"]
        self.assertEqual(len({record["event_id"] for record in records}), len(records))
        write, delete = records
        self.assertEqual(write["entity_id"], delete["entity_id"])
        self.assertEqual(delete["operation"], "delete")
        self.assertGreater(delete["revision"], write["revision"])
        self.assertNotIn("value", delete)
        committed = batch["base_sequence"] + len(records)
        self.assertEqual(ack["confirmed_sequence"], committed)
        self.assertEqual(ack["batch_id"], batch["batch_id"])
        self.assertEqual(ack["stream_id"], batch["stream_id"])
        self.assertGreater(self.example("invalid-replica-ack")["confirmed_sequence"], committed)


unittest.main()
