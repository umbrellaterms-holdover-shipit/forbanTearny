"""Console copies and a wrapper for commands such as unittest and pip."""
from forbantearny.config import resource_path

import os
from pathlib import Path
import re
import subprocess
import sys
import traceback
from contextlib import contextmanager, redirect_stderr, redirect_stdout


REPORTS = resource_path("data") / "pastoral_sim/reports"
REPORT_ENV = "PASTORAL_SIM_REPORT_ACTIVE"


class Tee:
    def __init__(self, console, report):
        self.console = console
        self.report = report

    def write(self, text):
        self.console.write(text)
        self.report.write(text)
        self.flush()
        return len(text)

    def flush(self):
        self.console.flush()
        self.report.flush()


@contextmanager
def console_report(command: str, directory: Path = REPORTS):
    """Reserve an ID above existing reports; never fill gaps or overwrite."""
    directory.mkdir(parents=True, exist_ok=True)
    name = re.sub(r"[^A-Za-z0-9_-]+", "-", command).strip("-") or "command"
    pattern = re.compile(rf"{re.escape(name)}-([0-9]{{4}})\.log")
    highest = max((int(match.group(1)) for entry in directory.iterdir()
                   if (match := pattern.fullmatch(entry.name))), default=0)
    for number in range(highest + 1, 10000):
        path = directory / f"{name}-{number:04d}.log"
        try:
            report = path.open("x", encoding="utf-8")
            break
        except FileExistsError:
            continue
    else:
        raise RuntimeError(f"Four-digit run ID limit reached for {name}")
    with report, redirect_stdout(Tee(sys.stdout, report)), redirect_stderr(Tee(sys.stderr, report)):
        print(f"Report: {path}")
        try:
            yield path
        except Exception:
            traceback.print_exc()
            raise SystemExit(1) from None


def command_name(args: list[str]) -> str:
    executable = Path(args[0]).stem
    if executable.lower().startswith("python") and len(args) >= 3 and args[1] == "-m":
        return f"python-m-{args[2]}"
    return executable


def main() -> None:
    args = sys.argv[1:]
    with console_report(command_name(args) if args else "report-command"):
        if not args:
            print("Usage: python -m pastoral_sim.reporting COMMAND [ARG ...]", file=sys.stderr)
            raise SystemExit(2)
        print(f"Command: {subprocess.list2cmdline(args)}")
        environment = dict(os.environ, **{REPORT_ENV: "1", "PYTHONUNBUFFERED": "1",
                                         "PYTHONIOENCODING": "utf-8"})
        # Merge both streams before copying so their emitted order is retained.
        with subprocess.Popen(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              text=True, encoding="utf-8", errors="replace",
                              env=environment) as process:
            for line in process.stdout:
                sys.stdout.write(line)
            code = process.wait()
        print(f"Exit code: {code}")
        raise SystemExit(code)


if __name__ == "__main__":
    main()
