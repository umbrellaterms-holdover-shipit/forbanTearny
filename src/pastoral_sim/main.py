import argparse
from contextlib import nullcontext
import os

from .config import Config
from .policies import GreedyMobilityPolicy, NeverMovePolicy
from .simulation import run, summary
from .reporting import REPORT_ENV, console_report


def main() -> None:
    # A wrapping command already captures both streams; avoid duplicate reports.
    with nullcontext() if os.environ.get(REPORT_ENV) else console_report("pastoral-sim"):
        run_command()


def run_command() -> None:
    parser = argparse.ArgumentParser(description="Six-site pastoral mobility experiment")
    parser.add_argument("--summary-only", action="store_true", help="Suppress event logs")
    args = parser.parse_args()
    config = Config()
    results = []
    on_event = None if args.summary_only else lambda event: print(event, flush=True)
    for policy in (NeverMovePolicy(), GreedyMobilityPolicy()):
        print(f"Running {type(policy).__name__}", flush=True)
        result = run(config, policy, on_event=on_event)
        results.append(result)
        print(summary(result), "\n")
    difference = results[1].final_herd - results[0].final_herd
    print(f"Comparison: mobile minus stationary final herd = {difference:+d}")


if __name__ == "__main__":
    main()
