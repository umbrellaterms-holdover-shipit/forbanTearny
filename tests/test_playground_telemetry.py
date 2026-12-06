import json
from pathlib import Path
import tempfile
import unittest
from forbantearny.playground.telemetry import Session,summarize


class TelemetryTest(unittest.TestCase):
    def test_cli_privacy_and_duplicates(self):
        with tempfile.TemporaryDirectory() as folder:
            s=Session(folder)
            if s.path is None:self.skipTest("Telemetry disabled")
            s.command("bytes","peek",True,20)
            s.command("private-name","private-file.txt",False,1)
            s.close()
            data=s.path.read_text()
            self.assertNotIn("private-name",data)
            self.assertNotIn("private-file",data)
            copy=Path(folder)/"copy.jsonl";copy.write_text(data)
            report=summarize([s.path,copy])
            self.assertEqual(report["sessions"],1)
            self.assertEqual(report["complete_sessions"],1)
            self.assertEqual(report["instruments"]["cli:bytes"]["operations"]["peek"],1)

    def test_java_aggregate_partial_tail(self):
        with tempfile.TemporaryDirectory() as folder:
            path=Path(folder)/"java.jsonl"
            records=[{"event":"session_start","schema":1,"session":"x","client":"java"},
                     {"event":"window_open","instrument":"keflex","window":1},
                     {"event":"window_interval","instrument":"keflex","shown_ms":10000,"focused_ms":8000,"active_ms":4000,
                      "action_counts":{"Ingest":2},"operations":{"ordinary:ingest":{"calls":2,"failures":1},"background:info":{"calls":10,"failures":0}}}]
            path.write_text("\n".join(map(json.dumps,records))+"\n{")
            r=summarize([path])
            self.assertEqual(r["incomplete_sessions"],1)
            self.assertEqual(r["malformed_records_or_files"],1)
            t=r["instruments"]["keflex"]
            self.assertEqual(t["active_ms"],4000)
            self.assertEqual(t["background_calls"],10)
            self.assertEqual(t["failures"],1)
