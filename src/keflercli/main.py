from __future__ import annotations
import argparse
import sys
from pathlib import Path


# =============================================================================
# Command Handlers
# =============================================================================

def cmd_example(args):
    """Handler for a top-level command."""
    print(f"Executing example command with input: {args.input}")
    if args.json:
        print("Format: JSON")


# =============================================================================
# Shared Argument Helpers
# =============================================================================

def _add_common_flags(parser: argparse.ArgumentParser):
    """Helper to attach identical flags across multiple commands."""
    parser.add_argument("--json", action="store_true", help="Format output as JSON")
    parser.add_argument("--out", type=Path, help="Path to output file")


# =============================================================================
# Main Entrypoint & Router
# =============================================================================

def entrypoint(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="mycli",
        description="Flat CLI skeleton.",
    )
    
    # Subcommand manager, enables subparsers support
    subparsers = parser.add_subparsers(required=True)

    # -------------------------------------------------------------------------
    # Command: mycli example --input <path>
    # -------------------------------------------------------------------------
    example_namespace_subparser = subparsers.add_parser("example", help="An example command")
    example_namespace_subparser.add_argument("--input", "-i", required=True, help="Input path")
    _add_common_flags(example_namespace_subparser)
    example_namespace_subparser.set_defaults(func=cmd_example)

    # -------------------------------------------------------------------------
    # Execution Dispatch
    # -------------------------------------------------------------------------
    args = parser.parse_args(argv)
    
    # Directly execute whichever function was bound to set_defaults
    args.func(args)
    return 0


if __name__ == "__main__":
    sys.exit(entrypoint())