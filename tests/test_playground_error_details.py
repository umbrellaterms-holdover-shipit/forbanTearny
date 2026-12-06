import json
import tempfile
import unittest
from pathlib import Path
from forbantearny.playground.error_details import diagnostic
from forbantearny.playground.telemetry import Session, summarize
from forbantearny.playground.shell import split_command


class ErrorDetailsTest(unittest.TestCase):
    def test_private_message_not_logged(self):
        try:
            split_command('"PRIVATE_SENTINEL')
        except ValueError as exc:
            details=diagnostic(exc)
            self.assertEqual(details["type"],"ValueError")
            self.assertTrue(any(f["source"]=="forbantearny.playground.shell" for f in details["frames"]))
            with tempfile.TemporaryDirectory() as folder:
                session=Session(folder)
                if session.path is None:self.skipTest("Telemetry disabled")
                session.failure(None,"PRIVATE_SENTINEL",exc)
                session.close()
                self.assertNotIn("PRIVATE_SENTINEL",session.path.read_text())
                report=summarize([session.path])
                self.assertEqual(report["error_groups"][0]["count"],1)
                self.assertEqual(report["error_groups"][0]["operation"],"unknown-command")

    def test_exception_text_and_custom_type_excluded(self):
        class SecretIdentifier(Exception):pass
        try:
            raise SecretIdentifier("PRIVATE_SENTINEL")
        except Exception as exc:
            text=json.dumps(diagnostic(exc))
            self.assertNotIn("PRIVATE_SENTINEL",text)
            self.assertNotIn("SecretIdentifier",text)
