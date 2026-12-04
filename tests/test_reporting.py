from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from pastoral_sim.reporting import command_name, console_report


class ReportingTests(unittest.TestCase):
    def test_deleted_earlier_report_does_not_reuse_id(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with redirect_stdout(io.StringIO()):
                with console_report("example", root) as first:
                    pass
                with console_report("example", root):
                    pass
                first.unlink()
                with console_report("example", root) as third:
                    pass
            self.assertEqual(third.name, "example-0003.log")
            self.assertFalse(first.exists())

    def test_id_limit_does_not_fill_gaps(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "example-9999.log").touch()
            with self.assertRaisesRegex(RuntimeError, "limit reached"):
                with console_report("example", root):
                    pass
            self.assertFalse((root / "example-0001.log").exists())

    def test_both_streams_and_collision_safe_four_character_ids(self):
        with tempfile.TemporaryDirectory() as directory:
            console = io.StringIO()
            with redirect_stdout(console), redirect_stderr(console):
                with console_report("example", Path(directory)) as first:
                    print("stdout line")
                    print("stderr line", file=sys.stderr)
                with console_report("example", Path(directory)) as second:
                    print("next run")
            self.assertEqual(first.name, "example-0001.log")
            self.assertEqual(second.name, "example-0002.log")
            self.assertIn("stdout line\nstderr line\n", first.read_text(encoding="utf-8"))
            self.assertEqual(console.getvalue(), first.read_text(encoding="utf-8")
                             + second.read_text(encoding="utf-8"))

    def test_exceptions_are_copied(self):
        with tempfile.TemporaryDirectory() as directory:
            console = io.StringIO()
            with redirect_stdout(console), redirect_stderr(console):
                with self.assertRaises(SystemExit) as error:
                    with console_report("failure", Path(directory)) as path:
                        raise ValueError("example failure")
            self.assertEqual(error.exception.code, 1)
            self.assertIn("ValueError: example failure", path.read_text(encoding="utf-8"))

    def test_wrapper_captures_child_stderr_and_preserves_exit_status(self):
        # Use a temporary report location without changing the project configuration.
        with tempfile.TemporaryDirectory() as directory:
            code = (
                "import sys; from pathlib import Path; from functools import partial; "
                "from pastoral_sim import reporting; "
                f"reporting.console_report = partial(reporting.console_report, directory=Path({directory!r})); "
                "reporting.main()"
            )
            child = "import sys; print('child out'); print('child err', file=sys.stderr); sys.exit(7)"
            result = subprocess.run([sys.executable, "-c", code, sys.executable, "-c", child],
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode, 7)
            report = next(Path(directory).glob("*.log")).read_text(encoding="utf-8")
            self.assertIn("child out\nchild err\n", report)
            self.assertIn("Exit code: 7", report)
            self.assertEqual(result.stdout, report)

    def test_module_command_name(self):
        self.assertEqual(command_name([sys.executable, "-m", "unittest", "discover"]),
                         "python-m-unittest")
