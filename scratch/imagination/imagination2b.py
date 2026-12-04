#!/usr/bin/env python3
"""Generate a Z3Py world-enumeration snippet from a Python source file.

Reads source with ast.parse; never imports or executes it.

Usage:
    python z3_world_generator.py rules.py
    python z3_world_generator.py rules.py -n 25 -o worlds_snippet.py
"""

import argparse
import ast
from pathlib import Path
import sys


def function_name(node: ast.AST) -> str | None:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        return node.attr
    return None


def assigned_names(node: ast.AST) -> list[str]:
    if isinstance(node, ast.Assign):
        return [target.id for target in node.targets if isinstance(target, ast.Name)]
    if isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
        return [node.target.id]
    return []


def extract(source: str) -> tuple[str, list[str]]:
    tree = ast.parse(source)
    solvers: list[str] = []
    variables: list[str] = []
    seen: set[str] = set()

    # Top-level declarations only: do not mistake a variable in a test helper
    # or a nested scope for a symbol available to the appended snippet.
    for node in tree.body:
        value = node.value if isinstance(node, (ast.Assign, ast.AnnAssign)) else None
        if not isinstance(value, ast.Call):
            continue
        call = function_name(value.func)
        names = assigned_names(node)
        if call in ("Solver", "SolverFor"):
            solvers.extend(names)
        elif call == "Bool":
            for name in names:
                if name not in seen:
                    variables.append(name)
                    seen.add(name)
        elif call == "Bools":
            # Supports: a, b = Bools('a b')
            if isinstance(node, ast.Assign):
                for target in node.targets:
                    if isinstance(target, (ast.Tuple, ast.List)):
                        for elt in target.elts:
                            if isinstance(elt, ast.Name) and elt.id not in seen:
                                variables.append(elt.id)
                                seen.add(elt.id)

    if not solvers:
        raise ValueError("No top-level assignment like s = Solver() found")
    if not variables:
        raise ValueError("No top-level Bool(...) / unpacked Bools(...) declarations found")

    # Prefer the solver receiving add(...) calls, if more than one is declared.
    add_counts = {s: 0 for s in solvers}
    for node in ast.walk(tree):
        if isinstance(node, ast.Call) and isinstance(node.func, ast.Attribute) and node.func.attr == "add":
            if isinstance(node.func.value, ast.Name) and node.func.value.id in add_counts:
                add_counts[node.func.value.id] += 1
    solver = max(solvers, key=lambda s: add_counts[s])
    return solver, variables


def generate(solver: str, variables: list[str], count: int) -> str:
    lines = [
        "# Enumerate distinct worlds across ALL declared Boolean variables.",
        "# Append this snippet after the Z3 declarations and constraints.",
        "variables = [",
    ]
    lines.extend(f"    {name}," for name in variables)
    lines += [
        "]",
        "",
        f"for n in range({count}):",
        f"    if {solver}.check() != sat:",
        '        print("No more worlds.")',
        "        break",
        "",
        f"    world = {solver}.model()",
        '    print(f"\\nWORLD {n + 1}")',
        "",
        "    for variable in variables:",
        '        print(variable, "=", world.eval(variable, model_completion=True))',
        "",
        "    # Exclude the entire assignment to the selected variables.",
        f"    {solver}.add(Or([",
        "        variable != world.eval(variable, model_completion=True)",
        "        for variable in variables",
        "    ]))",
        "",
    ]
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Existing Python file with Z3 Bool declarations")
    parser.add_argument("-n", "--worlds", type=int, default=10, help="Number of worlds (default: 10)")
    parser.add_argument("-o", "--output", type=Path, help="Write the generated snippet to this file")
    args = parser.parse_args()
    if args.worlds < 1:
        parser.error("--worlds must be at least 1")
    try:
        solver, variables = extract(args.source.read_text(encoding="utf-8"))
        snippet = generate(solver, variables, args.worlds)
        if args.output:
            args.output.write_text(snippet, encoding="utf-8")
            print(f"Wrote {args.output} ({len(variables)} Boolean variables; solver {solver})")
        else:
            print(snippet, end="")
        return 0
    except (OSError, SyntaxError, ValueError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
