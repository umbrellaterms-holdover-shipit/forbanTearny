"""No external model, hardware, provider or dependency installation required."""
import tempfile
import unittest
from pathlib import Path

from forbantearny.playground.registry import describe, invoke, new_instance
from forbantearny.playground.shell import completions, execute, make_session, split_command


class PlaygroundShellTest(unittest.TestCase):
    def setUp(self):
        self.session = make_session()

    def run_command(self, line):
        return execute(self.session, line)

    def test_windows_paths_quotes_unicode(self):
        self.assertEqual(split_command(r'load "C:\My Folder\猫.txt"'),
                         ["load", r"C:\My Folder\猫.txt"])
        self.assertEqual(split_command('tokens "she said ""hello"""'), ["tokens", 'she said "hello"'])
        self.assertEqual(split_command('tokens ""'), ["tokens", ""])
        self.assertEqual(split_command(r'load C:\plain\file.txt'), ["load", r"C:\plain\file.txt"])
        with self.assertRaises(ValueError):
            split_command('load "unclosed')

    def test_instance_lifecycle(self):
        self.run_command("use bytes first")
        self.run_command("use bytes second")
        self.assertEqual(len(self.run_command("instances")), 2)
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "small file.bin"
            path.write_bytes(b"\x00\xff\xff")
            self.run_command(f'load "{path}"')
            self.assertEqual(self.run_command("histogram")["counts"], {"00": 1, "FF": 2})
            self.assertEqual(self.run_command("peek 1 2")["hex"], "ff ff")
            self.run_command("switch first")
            self.assertEqual(self.run_command("info")["bytes"], 4096)
            self.run_command("back")
            self.run_command("use bytes second")
            self.assertEqual(self.run_command("info")["bytes"], 3)
            self.run_command("reset")
            self.assertEqual(self.run_command("info")["bytes"], 4096)
        self.run_command("close second")
        self.assertIsNone(self.session["current"])
        self.run_command("exit")
        self.assertFalse(self.session["running"])
        self.assertFalse(self.session["instances"])

    def test_existing_config_operations(self):
        self.run_command("use config")
        with tempfile.TemporaryDirectory() as folder:
            self.run_command(f'set-root "{folder}"')
            self.assertEqual(Path(self.run_command("root")), Path(folder).resolve())
            self.assertIn("models", self.run_command("paths"))
            self.assertTrue(all("available" in item for item in self.run_command("models")))

    def test_tokenization(self):
        self.run_command("use language")
        result = self.run_command('tokens "The river flows."')
        self.assertEqual(set(result), {"search", "index", "corpus"})
        self.assertIn("river", result["search"])

    def test_invalid_and_discovery(self):
        with self.assertRaises(ValueError):
            self.run_command("missing")
        self.run_command("use bytes")
        with self.assertRaises(ValueError):
            self.run_command("peek -1")
        with self.assertRaises(ValueError):
            self.run_command("peek 0 999999")
        with self.assertRaises(ValueError):
            self.run_command("load")
        with self.assertRaises(ValueError):
            self.run_command("use config bytes")
        self.assertIn("histogram", completions(self.session, "hist"))
        self.assertIn("bytes", completions(self.session, "use b"))
        self.assertIn("peek", self.run_command("help"))
        self.assertIn("params", describe("bytes")["bytes"]["operations"]["peek"])

    def test_registry_independent_of_shell(self):
        instances = {}
        new_instance(instances, "bytes", "a")
        self.assertEqual(invoke(instances, "a", "peek", [0, 1])["hex"], "41")


if __name__ == "__main__":
    unittest.main()
