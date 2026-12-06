import io
import json
import unittest
from forbantearny.playground.worker import serve


class WorkerTest(unittest.TestCase):
    def session(self, *messages):
        requests = b"".join(json.dumps(dict(message, id=str(i), version=1)).encode() + b"\n"
                            for i, message in enumerate(messages))
        output = io.BytesIO()
        serve(io.BytesIO(requests), output)
        return [json.loads(line) for line in output.getvalue().splitlines()]

    def test_corpus_connect(self):
        import os
        import tempfile
        from pathlib import Path
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as folder:
            with patch.dict(os.environ, {"FORBANTEARNY_TEXT_REPOSITORY": str(Path(folder) / "index.sqlite3")}):
                replies = self.session(
                    {"action": "hello"},
                    {"action": "open", "capability": "corpus", "name": "toy"},
                    {"action": "invoke", "name": "toy", "operation": "stats"},
                    {"action": "shutdown"},
                )
        self.assertTrue(all(reply["ok"] for reply in replies), replies)
        self.assertEqual(replies[2]["result"]["files"], 0)

    def test_lifecycle_and_errors(self):
        replies = self.session(
            {"action": "hello"},
            {"action": "open", "capability": "bytes", "name": "a"},
            {"action": "invoke", "name": "a", "operation": "peek", "args": [0, 1]},
            {"action": "invoke", "name": "a", "operation": "missing"},
            {"action": "reset", "name": "a"},
            {"action": "close", "name": "a"},
            {"action": "instances"},
            {"action": "shutdown"},
        )
        self.assertEqual([r["id"] for r in replies], list(map(str, range(8))))
        self.assertEqual(replies[0]["result"]["version"], 1)
        self.assertEqual(replies[2]["result"]["hex"], "41")
        self.assertFalse(replies[3]["ok"])
        self.assertEqual(replies[6]["result"], {})

    def test_ipc(self):
        replies = self.session(
            {"action": "open", "capability": "ipc", "name": "a"},
            {"action": "invoke", "name": "a", "operation": "roundtrip", "args": ["猫"]},
        )
        result = replies[1]["result"]
        self.assertEqual(result["received"], "猫")
        self.assertEqual(result["bytes"], 3)
        self.assertEqual(result["published"]["ready"], 1)
        self.assertEqual(result["claimed"]["reading"], 1)
        self.assertEqual(result["after"]["empty"], 2)

    def test_bad_frames(self):
        output = io.BytesIO()
        serve(io.BytesIO(b"not json\n" + b"x" * 65537 + b"\n"), output)
        self.assertEqual(len(output.getvalue().splitlines()), 1)
        self.assertFalse(json.loads(output.getvalue())["ok"])


if __name__ == "__main__":
    unittest.main()
