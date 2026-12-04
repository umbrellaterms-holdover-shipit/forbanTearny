"""Plain positional CLI for imagination.py.

Usage: python imagination_cli.py SOURCE [RULES] [WORLDS] [SEED] [SNIPPET_OUTPUT]
Example: python imagination_cli.py imagination.py 20 10 42 worlds_snippet.py
"""

import sys
if __package__:
    from .imagination2 import run
else:
    from imagination2 import run


def main():
    args = sys.argv[1:]
    if not 1 <= len(args) <= 5:
        print("Usage: python imagination_cli.py SOURCE [RULES] [WORLDS] [SEED] [SNIPPET_OUTPUT]")
        return 1

    source_file = args[0]
    rule_count = int(args[1]) if len(args) >= 2 else 10
    world_count = int(args[2]) if len(args) >= 3 else 10
    seed = int(args[3]) if len(args) >= 4 else 42
    snippet_output = args[4] if len(args) >= 5 else None
    run(source_file, rule_count, world_count, seed, snippet_output)
    return 0


if __name__ == "__main__":
    sys.exit(main())
