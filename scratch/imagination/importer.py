"""Turn answers.json into protected possibilities and proposed Z3 rules.

Reads the seed as syntax, never imports or executes it. No CLI arguments.
Requires: pip install z3-solver
"""

import ast
import hashlib
import json
from itertools import combinations, product
from pathlib import Path

from z3 import And, Not, Solver, sat, unsat
from z3.z3util import get_vars
if __package__:
    from .imagination2 import extract_z3, interpret_z3, to_code
else:
    from imagination2 import extract_z3, interpret_z3, to_code


def condition(literals, symbols):
    terms = []
    for name, value in sorted(literals.items()):
        if name not in symbols or type(value) is not bool:
            raise ValueError(f"Unknown variable or invalid value: {name}={value}")
        terms.append(symbols[name] if value else Not(symbols[name]))
    if not terms:
        raise ValueError("Empty question")
    return And(*terms)


def condition_code(literals):
    terms = [name if value else f"Not({name})"
             for name, value in sorted(literals.items())]
    return "And(" + ", ".join(terms) + ")"


def read_answers(questions_file, answers_file):
    questions = json.loads(Path(questions_file).read_text(encoding="utf-8"))["questions"]
    answers = json.loads(Path(answers_file).read_text(encoding="utf-8"))["answers"]

    by_id = {}
    for question in questions:
        qid = question["id"]
        literals = question["literals"]
        expected = hashlib.sha256(
            json.dumps(sorted(literals.items())).encode("utf-8")
        ).hexdigest()[:16]
        if qid != expected or qid in by_id:
            raise ValueError(f"Invalid or duplicate question ID: {qid}")
        by_id[qid] = question

    seen = set()
    for answer in answers:
        qid = answer["id"]
        if qid in seen or qid not in by_id:
            raise ValueError(f"Duplicate or unknown answer ID: {qid}")
        if answer["answer"] not in ("yes", "no", "unsure"):
            raise ValueError(f"Invalid answer for {qid}")
        seen.add(qid)

    print(f"Questions: {len(questions)} | Answers: {len(answers)} | "
          f"YES: {sum(a['answer'] == 'yes' for a in answers)} | "
          f"NO: {sum(a['answer'] == 'no' for a in answers)} | "
          f"Unanswered: {len(by_id) - len(seen)}")
    return questions, answers, by_id


def read_possibilities(path, symbols):
    if not Path(path).exists():
        return {}
    tree = ast.parse(Path(path).read_text(encoding="utf-8"))
    for statement in tree.body:
        if not isinstance(statement, ast.Assign):
            continue
        if len(statement.targets) != 1 or not isinstance(statement.targets[0], ast.Name):
            continue
        if statement.targets[0].id != "POSSIBILITIES":
            continue
        if not isinstance(statement.value, ast.Dict):
            raise ValueError("POSSIBILITIES must be a dictionary")
        result = {}
        for key, value in zip(statement.value.keys, statement.value.values):
            qid = ast.literal_eval(key)
            if not isinstance(qid, str) or qid in result:
                raise ValueError("Invalid possibility ID")
            result[qid] = interpret_z3(value, symbols)
        return result
    raise ValueError(f"Could not find POSSIBILITIES in {path}")


def check_possible(solver, expr=None):
    outcome = solver.check() if expr is None else solver.check(expr)
    if outcome == sat:
        return True
    if outcome == unsat:
        return False
    raise RuntimeError(f"Z3 could not determine satisfiability: {outcome}")


def logical_diff(before, after, questions, symbols):
    # Exhaustive for literals and pairs; also test every exported question.
    patterns = {}
    names = sorted(symbols)
    for size in (1, 2):
        for selected in combinations(names, size):
            for values in product((False, True), repeat=size):
                literals = dict(zip(selected, values))
                key = tuple(sorted(literals.items()))
                patterns[key] = literals
    for question in questions:
        literals = question["literals"]
        patterns[tuple(sorted(literals.items()))] = literals

    changes = []
    for literals in patterns.values():
        expr = condition(literals, symbols)
        if check_possible(before, expr) and not check_possible(after, expr):
            changes.append({"literals": literals, "z3": condition_code(literals)})
    return len(patterns), changes


def write_possibilities(path, possibilities, symbols):
    used_names = set()
    for expr in possibilities.values():
        used_names.update(str(var) for var in get_vars(expr))
    lines = ["# Protected YES answers. These are not world constraints.",
             "from z3 import *", ""]
    for name in sorted(used_names):
        if name not in symbols:
            raise ValueError(f"Protected expression uses unknown variable: {name}")
        lines.append(f"{name} = Bool({name!r})")
    lines += ["", "POSSIBILITIES = {"]
    for qid, expr in sorted(possibilities.items()):
        lines.append(f"    {qid!r}: {to_code(expr)},")
    lines += ["}", ""]
    Path(path).write_text("\n".join(lines), encoding="utf-8")


def main():
    folder = Path(__file__).resolve().parent
    seed_file = folder / "imagination2a.py"
    questions_file = Path("questions.json")
    answers_file = Path("answers.json")
    possibilities_file = folder / "possibilities.py"
    proposed_file = folder / "proposed_rules.py"
    next_rules_file = folder / "imagination2a_next.py"
    diff_file = Path("diff.json")

    questions, answers, by_id = read_answers(questions_file, answers_file)
    _, symbols, rules = extract_z3(seed_file)
    protected = read_possibilities(possibilities_file, symbols)
    proposals = []

    for answer in answers:
        qid = answer["id"]
        expr = condition(by_id[qid]["literals"], symbols)
        if answer["answer"] == "yes":
            if qid in protected and protected[qid].sexpr() != expr.sexpr():
                raise ValueError(f"Changed meaning of protected question: {qid}")
            protected[qid] = expr
        elif answer["answer"] == "no":
            proposals.append((qid, by_id[qid]["literals"], Not(expr)))

    before = Solver()
    before.add(*rules)
    after = Solver()
    after.add(*rules, *[expr for _, _, expr in proposals])
    base_ok = check_possible(before)
    updated_ok = check_possible(after)
    broken_before = [qid for qid, expr in protected.items()
                     if not check_possible(before, expr)] if base_ok else list(protected)
    broken_after = [qid for qid, expr in protected.items()
                    if not check_possible(after, expr)] if updated_ok else list(protected)
    if updated_ok:
        tested, changes = logical_diff(before, after, questions, symbols)
    else:
        tested, changes = 0, []

    report = {
        "status": "legal" if base_ok and updated_ok and not broken_before and not broken_after else "review_required",
        "before_satisfiable": base_ok,
        "after_satisfiable": updated_ok,
        "proposed_no_rules": len(proposals),
        "protected_yes_possibilities": len(protected),
        "broken_before": broken_before,
        "broken_after": broken_after,
        "expressions_tested": tested,
        "newly_impossible": changes,
        "diff_scope": "all single literals, all pairs, and questions.json expressions"
    }
    Path(diff_file).write_text(json.dumps(report, indent=2), encoding="utf-8")

    if broken_before:
        print("WARNING: Existing rules already contradict confirmed YES answers.")
    if broken_after:
        print("WARNING: Proposed NO answers would destroy protected YES answers.")

    if not broken_before:
        write_possibilities(possibilities_file, protected, symbols)

    lines = ["# Proposed NO answers. Review before adding to the seed."]
    for qid, literals, expr in proposals:
        lines.append(f"# {qid}")
        lines.append(f"s.add(Not({condition_code(literals)}))")
    Path(proposed_file).write_text("\n".join(lines) + "\n", encoding="utf-8")

    if report["status"] == "legal":
        text = Path(seed_file).read_text(encoding="utf-8")
        Path(next_rules_file).write_text(text.rstrip() + "\n\n" + "\n".join(lines) + "\n", encoding="utf-8")

    print("Status:", report["status"])
    print("Newly impossible expressions:", len(changes))
    print("Report:", diff_file)
    print("Protected YES file:", possibilities_file)
    print("Proposed NO file:", proposed_file)
    if report["status"] == "legal":
        print("Reviewable next seed:", next_rules_file)


if __name__ == "__main__":
    main()
