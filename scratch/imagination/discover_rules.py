"""Find high-coverage yes/no questions in Boolean Z3 world CSVs.

Requires: pip install z3-solver
Edit settings in main(); no command-line arguments. The seed file is parsed,
never executed. No seed rules are changed.
"""

import ast
import csv
from itertools import combinations
from pathlib import Path
import json
import hashlib

from z3 import And, Bool, BoolVal, Implies, Not, Or, Solver, Xor, sat

def question_id(literals):
    text = json.dumps(sorted(literals))
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]

def expression(node, symbols):
    if isinstance(node, ast.Name) and node.id in symbols:
        return symbols[node.id]
    if isinstance(node, ast.Constant) and type(node.value) is bool:
        return BoolVal(node.value)
    if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and not node.keywords:
        name = node.func.id
        if name == "Bool" and len(node.args) == 1 and isinstance(node.args[0], ast.Constant) and isinstance(node.args[0].value, str):
            return Bool(node.args[0].value)
        if name in ("And", "Or", "Not", "Implies", "Xor"):
            args = [expression(arg, symbols) for arg in node.args]
            if name == "And" and args: return And(*args)
            if name == "Or" and args: return Or(*args)
            if name == "Not" and len(args) == 1: return Not(args[0])
            if name == "Implies" and len(args) == 2: return Implies(*args)
            if name == "Xor" and len(args) == 2: return Xor(*args)
    raise ValueError("Not a supported Z3 expression")


def read_constraints(path):
    tree = ast.parse(Path(path).read_text(encoding="utf-8"))
    symbols = {}
    constraints = []
    solvers = set()

    for statement in tree.body:
        if isinstance(statement, ast.Assign) and len(statement.targets) == 1:
            target = statement.targets[0]
            value = statement.value
            if isinstance(target, ast.Name) and isinstance(value, ast.Call) and isinstance(value.func, ast.Name):
                if value.func.id == "Solver":
                    solvers.add(target.id)
                    continue
                try:
                    symbols[target.id] = expression(value, symbols)
                except (ValueError, TypeError):
                    pass
        if isinstance(statement, ast.Expr) and isinstance(statement.value, ast.Call):
            call = statement.value
            if (isinstance(call.func, ast.Attribute) and call.func.attr == "add"
                    and isinstance(call.func.value, ast.Name)
                    and call.func.value.id in solvers):
                for arg in call.args:
                    try:
                        constraints.append(expression(arg, symbols))
                    except (ValueError, TypeError):
                        pass
    return symbols, constraints


def discover(folder, seed_file, limit=20, max_conditions=3,
             min_percent=5, answered_ids=None):
    answered_ids = set(answered_ids or [])
    symbols, constraints = read_constraints(seed_file)
    solver = Solver()
    solver.add(*constraints)
    if solver.check() != sat:
        raise ValueError("Seed Z3 rules are inconsistent")

    ranked = []
    summaries = []
    for csv_file in sorted(Path(folder).glob("subworld_*.csv")):
        with open(csv_file, newline="", encoding="utf-8-sig") as file:
            reader = csv.DictReader(file)
            names = reader.fieldnames
            if not names or len(names) != len(set(names)):
                raise ValueError(f"Invalid CSV header: {csv_file}")
            if any(name not in symbols for name in names):
                raise ValueError(f"Unknown Z3 variables in: {csv_file}")

            rows = set()
            for row in reader:
                values = tuple(row[name].strip().lower() for name in names)
                if any(value not in ("true", "false") for value in values):
                    raise ValueError(f"Non-Boolean value in: {csv_file}")
                rows.add(values)

        total = len(rows)
        summaries.append((csv_file.name, len(names), total))
        if total == 0 or len(names) < 2:
            continue

        columns = {(name, value): 0 for name in names for value in (False, True)}
        for index, values in enumerate(sorted(rows)):
            for name, value in zip(names, values):
                columns[(name, value == "true")] |= 1 << index

        for size in range(2, min(max_conditions, len(names)) + 1):
            for selected_names in combinations(names, size):
                for pattern in range(1 << size):
                    literals = tuple(
                        (name, bool(pattern & (1 << i)))
                        for i, name in enumerate(selected_names)
                    )
                    bits = columns[literals[0]]
                    for literal in literals[1:]:
                        bits &= columns[literal]
                    matches = bits.bit_count()
                    if matches and matches < total and matches * 100 >= min_percent * total:
                        ranked.append((matches / total, matches, total, csv_file.name, literals))

    # Highest local share first; fewer conditions break ties.
    ranked.sort(key=lambda x: (-x[0], len(x[4]), -x[1], x[3], x[4]))
    questions = []
    for share, matches, total, filename, literals in ranked:
        if question_id(literals) in answered_ids:
            continue
        condition = And(*[
            symbols[name] if value else Not(symbols[name])
            for name, value in literals
        ])
        if solver.check(condition) != sat:
            continue
        if solver.check(Not(condition)) != sat:
            continue
        questions.append((filename, matches, total, literals))
        if len(questions) >= limit:
            break

    return summaries, questions


def main():
    folder = Path(__file__).parent
    data_folder = folder.parents[1] / "data"
    csv_folder = data_folder / "explored_worlds"
    seed_file = folder / "imagination2a.py"
    answers_file = Path("answers.json")
    output_file = Path("questions.json")

    question_count = 20
    max_conditions = 3
    min_percent = 5

    answered_ids = set()

    if answers_file.exists():
        history = json.loads(answers_file.read_text(encoding="utf-8"))
        answered_ids = {
            item["id"] for item in history["answers"]
            if item["answer"] in ("yes", "no")
        }

    summaries, questions = discover(
        csv_folder, seed_file, question_count, max_conditions, min_percent, answered_ids
    )

    if not summaries:
        raise ValueError(f"No subworld_*.csv files found in {csv_folder}")

    output = {
        "seed_file": seed_file.name,
        "questions": []
    }

    for filename, count, total, literals in questions:
        condition = {name: value for name, value in literals}

        output["questions"].append({
            "id": question_id(literals),
            "subworld": filename,
            "literals": condition,
            "matching_worlds": count,
            "total_worlds": total
        })

    output_file.write_text(
        json.dumps(output, indent=2),
        encoding="utf-8"
    )

    for name, variables, worlds in summaries:
        print(f"{name}: {variables} variables, {worlds} worlds")

    print(f"\nExported {len(questions)} questions to {output_file}")

if __name__ == "__main__":
    main()
