"""One Z3 workspace: seed rules, rule candidates, and world enumeration.

Edit the simple values in main() and run this file directly.
The CLI is deliberately isolated in imagination_cli.py.

Only recognized top-level Z3 declarations and solver.add(...) calls are read
from source files; source files are never executed or imported.
Requires: pip install z3-solver
"""
from forbantearny.config import resource_path

import ast
import random
from pathlib import Path
import csv
import time

from z3.z3util import get_vars
from z3 import *


# ----------------------- Source extractor -----------------------

def interpret_z3(node, symbols):
    if isinstance(node, ast.Name) and node.id in symbols:
        return symbols[node.id]
    if isinstance(node, ast.Constant) and isinstance(node.value, bool):
        return BoolVal(node.value)
    if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and not node.keywords:
        name = node.func.id
        if name == "Bool" and len(node.args) == 1:
            value = node.args[0]
            if isinstance(value, ast.Constant) and isinstance(value.value, str):
                return Bool(value.value)
        if name in ("And", "Or", "Not", "Implies", "Xor"):
            args = [interpret_z3(arg, symbols) for arg in node.args]
            if name == "And" and args: return And(*args)
            if name == "Or" and args: return Or(*args)
            if name == "Not" and len(args) == 1: return Not(args[0])
            if name == "Implies" and len(args) == 2: return Implies(*args)
            if name == "Xor" and len(args) == 2: return Xor(*args)
    raise ValueError("Unsupported expression")


def extract_z3(source_file):
    path = Path(source_file)
    tree = ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
    symbols = {}
    constraints = []
    solvers = []
    add_counts = {}


    for stmt in tree.body:
        if isinstance(stmt, ast.Assign) and len(stmt.targets) == 1:
            target = stmt.targets[0]
            value = stmt.value
            if isinstance(value, ast.Call) and isinstance(value.func, ast.Name):
                if value.func.id in ("Solver", "SolverFor") and isinstance(target, ast.Name):
                    solvers.append(target.id)
                    add_counts[target.id] = 0
                    continue
                if value.func.id == "Bools" and isinstance(target, (ast.Tuple, ast.List)):
                    if len(value.args) == 1 and isinstance(value.args[0], ast.Constant) and isinstance(value.args[0].value, str):
                        names = value.args[0].value.split()
                        targets = target.elts
                        if len(targets) == len(names) and all(isinstance(t, ast.Name) for t in targets):
                            for t, name in zip(targets, names):
                                symbols[t.id] = Bool(name)
                    continue
            if isinstance(target, ast.Name):
                try:
                    symbols[target.id] = interpret_z3(value, symbols)
                except (ValueError, TypeError, IndexError, Z3Exception):
                    # Parsing unrelated Python is intentionally a no-op.
                    # Do not import, evaluate, or execute arbitrary source code.
                    continue
        if isinstance(stmt, ast.Expr) and isinstance(stmt.value, ast.Call):
            call = stmt.value
            if (isinstance(call.func, ast.Attribute) and call.func.attr == "add"
                and isinstance(call.func.value, ast.Name)
                and call.func.value.id in add_counts and not call.keywords):
                add_counts[call.func.value.id] += 1
                for arg in call.args:
                    try:
                        constraints.append(interpret_z3(arg, symbols))
                    except (ValueError, TypeError, IndexError):
                        pass
    if not solvers:
        raise ValueError("No top-level solver declaration found")
    solver_name = max(solvers, key=lambda name: add_counts[name])
    if not symbols:
        raise ValueError("No supported Bool declarations found")
    return solver_name, symbols, constraints


# ----------------------- Formatting -----------------------

def to_code(expr):
    if is_app_of(expr, Z3_OP_NOT):
        return "Not(" + to_code(expr.arg(0)) + ")"
    operations = {Z3_OP_AND: "And", Z3_OP_OR: "Or", Z3_OP_IMPLIES: "Implies", Z3_OP_XOR: "Xor"}
    for kind, name in operations.items():
        if is_app_of(expr, kind):
            return name + "(" + ", ".join(to_code(x) for x in expr.children()) + ")"
    if is_true(expr): return "True"
    if is_false(expr): return "False"
    return str(expr)


def to_english(expr):
    if is_app_of(expr, Z3_OP_NOT):
        return "not (" + to_english(expr.arg(0)) + ")"
    if is_app_of(expr, Z3_OP_AND):
        return " and ".join(to_english(x) for x in expr.children())
    if is_app_of(expr, Z3_OP_OR):
        return " or ".join(to_english(x) for x in expr.children())
    if is_app_of(expr, Z3_OP_IMPLIES):
        return "If " + to_english(expr.arg(0)) + ", then " + to_english(expr.arg(1)) + "."
    if is_app_of(expr, Z3_OP_XOR):
        return "either " + to_english(expr.arg(0)) + " or " + to_english(expr.arg(1)) + ", but not both"
    return str(expr).replace("_", " ")


def conjunct(items):
    return items[0] if len(items) == 1 else And(*items)


def conjunct_parts(expr):
    return list(expr.children()) if is_app_of(expr, Z3_OP_AND) else [expr]


# ----------------------- Rule candidate generator -----------------------

def offer_candidate(expression, existing, candidates):
    key = expression.sexpr()
    if key not in existing:
        candidates[key] = expression


def generate_rules(symbols, constraints, count=10, seed=42):
    if count < 0: raise ValueError("count must not be negative")
    if not count: return []
    solver = Solver()
    solver.add(*constraints)
    if solver.check() != sat:
        raise ValueError("Seed constraints are unsatisfiable")
    atoms = list({str(x): x for x in symbols.values() if is_bool(x) and x.num_args() == 0}.values())
    existing = {x.sexpr() for x in constraints}
    candidates = {}


    for rule in constraints:
        if not is_app_of(rule, Z3_OP_IMPLIES):
            continue
        conditions = conjunct_parts(rule.arg(0))
        consequences = conjunct_parts(rule.arg(1))
        for i in range(len(conditions)):
            rest = conditions[:i] + conditions[i + 1:]
            if rest:
                offer_candidate(Implies(conjunct(rest), rule.arg(1)), existing, candidates)
        for i in range(len(consequences)):
            for atom in atoms:
                for replacement in (atom, Not(atom)):
                    changed = consequences[:]
                    changed[i] = replacement
                    offer_candidate(Implies(rule.arg(0), conjunct(changed)), existing, candidates)
        for atom in atoms:
            for additional in (atom, Not(atom)):
                offer_candidate(Implies(And(rule.arg(0), additional), rule.arg(1)), existing, candidates)

    keys = list(candidates)
    random.Random(seed).shuffle(keys)
    result = []
    for key in keys:
        candidate = candidates[key]
        premise = candidate.arg(0)
        consequence = candidate.arg(1)

        # Can the rule actually apply?
        solver.push()
        solver.add(premise)
        reachable = solver.check() == sat
        solver.pop()
        if not reachable:
            continue

        # Can its proposed consequence happen?
        solver.push()
        solver.add(premise, consequence)
        yes = solver.check() == sat
        solver.pop()

        # Can the opposite happen?
        solver.push()
        solver.add(premise, Not(consequence))
        no = solver.check() == sat
        solver.pop()

        # Keep only genuinely undecided candidates.
        if yes and no:
            result.append((to_code(candidate), to_english(candidate)))
            if len(result) == count:
                break
    return result


# ----------------------- World generator -----------------------
def boolean_tree(expr, positions):
    """Compile a Z3 Boolean expression once for fast Python evaluation."""
    if is_true(expr):
        return ("constant", True)
    if is_false(expr):
        return ("constant", False)
    if expr.num_args() == 0:
        return ("variable", 1 << positions[str(expr)])

    operator = expr.decl().kind()
    if operator not in (Z3_OP_AND, Z3_OP_OR, Z3_OP_NOT,
                        Z3_OP_IMPLIES, Z3_OP_XOR):
        raise ValueError("Unsupported Boolean expression in rule premise: " + str(expr))
    return (operator, [boolean_tree(arg, positions) for arg in expr.children()])


def boolean_value(tree, bits):
    """Evaluate a compiled rule premise against a world encoded as an integer."""
    operation, args = tree
    if operation == "constant":
        return args
    if operation == "variable":
        return bool(bits & args)
    if operation == Z3_OP_NOT:
        return not boolean_value(args[0], bits)
    if operation == Z3_OP_AND:
        return all(boolean_value(arg, bits) for arg in args)
    if operation == Z3_OP_OR:
        return any(boolean_value(arg, bits) for arg in args)
    if operation == Z3_OP_IMPLIES:
        return not boolean_value(args[0], bits) or boolean_value(args[1], bits)
    if operation == Z3_OP_XOR:
        return boolean_value(args[0], bits) != boolean_value(args[1], bits)
    raise ValueError("Unsupported compiled Boolean operation")


def world_bits(model, variables):
    """Pack one satisfying Z3 model into an integer for fast deduplication."""
    bits = 0
    for i, variable in enumerate(variables):
        if is_true(model.eval(variable, model_completion=True)):
            bits |= 1 << i
    return bits


def block_world(solver, variables, bits):
    """Block a collision only when it actually occurs."""
    solver.add(Or(*[
        Not(variable) if bits & (1 << i) else variable
        for i, variable in enumerate(variables)
    ]))

def enumerate_subworld(variables, constraints, count):
    solver = Solver()
    solver.add(*constraints)

    worlds = []

    for _ in range(count):
        if solver.check() != sat:
            break

        model = solver.model()

        world = {
            str(var): is_true(model.eval(var, model_completion=True))
            for var in variables
        }

        worlds.append(world)

        solver.add(Or(*[
            var != model.eval(var, model_completion=True)
            for var in variables
        ]))

    return worlds

def generate_worlds(symbols, constraints, count=10000):
    groups = find_subworlds(symbols, constraints)
    worlds = {}

    for index, names in enumerate(groups, 1):
        variables = [symbols[name] for name in names]
        name_set = set(names)

        local_constraints = [
            rule for rule in constraints
            if set(str(v) for v in get_vars(rule)) <= name_set
        ]

        local_worlds = enumerate_subworld(
            variables, local_constraints, count
        )

        worlds[index] = local_worlds

        print(
            f"Subworld {index}: "
            f"{len(variables)} variables, "
            f"{len(local_worlds)} possible worlds"
        )

    return worlds

def find_subworlds(symbols, constraints):
    graph = {str(v): set() for v in symbols.values()}

    for rule in constraints:
        names = [str(v) for v in get_vars(rule)]
        for name in names:
            graph[name].update(names)

    groups = []
    unseen = set(graph)

    while unseen:
        group = set()
        pending = [unseen.pop()]

        while pending:
            name = pending.pop()
            group.add(name)
            pending.extend(graph[name] & unseen)
            unseen -= graph[name]

        groups.append(sorted(group))

    return sorted(groups, key=len, reverse=True)


def world_snippet(solver_name, symbols, count=10):
    """Produce source code to append to a Z3 file, if wanted."""
    names = [name for name, expr in symbols.items() if is_bool(expr) and expr.num_args() == 0]
    lines = ["# Append after Z3 declarations and constraints.", "variables = ["]
    lines.extend("    " + name + "," for name in names)
    lines += [
        "]", "",
        "for n in range(" + str(count) + "):",
        "    if " + solver_name + ".check() != sat:",
        '        print("No more worlds.")',
        "        break", "",
        "    world = " + solver_name + ".model()",
        '    print(f"\\nWORLD {n + 1}")',
        "    for variable in variables:",
        '        print(variable, "=", world.eval(variable, model_completion=True))',
        "",
        "    " + solver_name + ".add(Or([",
        "        variable != world.eval(variable, model_completion=True)",
        "        for variable in variables",
        "    ]))", ""
    ]
    return "\n".join(lines)


# ----------------------- Single shared entry point -----------------------

def run(source_file, rule_count=10, world_count=10, seed=42, snippet_output=None, print_output=True, previous_csvs=None):
    solver_name, symbols, constraints = extract_z3(source_file)
    subworlds = find_subworlds(symbols, constraints)

    for i, group in enumerate(subworlds, 1):
        print(f"SUBWORLD {i}: {len(group)} variables")
        print(", ".join(group))
        print()
    rules = generate_rules(symbols, constraints, rule_count, seed)
    worlds = generate_worlds(symbols, constraints, world_count)
    if print_output:
        print("Loaded", len(symbols), "symbols and", len(constraints), "constraints")
    
    if snippet_output is not None:
        Path(snippet_output).write_text(world_snippet(solver_name, symbols, world_count), encoding="utf-8")
        print("\nWrote world snippet to", snippet_output)
    return rules, worlds


def main():
    # Edit these settings. No CLI parsing in this file.
    source_file = Path(__file__).parent / "imagination2a.py"
    rule_count = 10
    world_count = 10_000
    seed = None
    previous_csvs = ['worlds.csv']
    snippet_output = None # "worlds_snippet.py"  # Example: "worlds_snippet.py"
    print_output = True
    print_worlds = False
    print_rules = False
    write_csv = True

    rules, worlds = run(source_file, rule_count, world_count, seed,
                    snippet_output, print_output, previous_csvs)

    if print_output and print_rules:
        print("\nCANDIDATE RULES:")
        for i, (code, sentence) in enumerate(rules, 1):
            print(f"# {i}. {sentence}")
            print(code)

    if worlds and write_csv:
        folder = (resource_path('data') / 'explored_worlds')
        folder.mkdir(parents=True, exist_ok=True)

        for index, rows in worlds.items():
            if not rows:
                continue

            with open(folder / f"subworld_{index}.csv", "w", newline="") as f:
                writer = csv.DictWriter(f, fieldnames=rows[0].keys())
                writer.writeheader()
                writer.writerows(rows)

def pretty_time(seconds):
    minutes, seconds = divmod(seconds, 60)
    hours, minutes = divmod(int(minutes), 60)

    if hours:
        return f"{hours}h {minutes}m {seconds:.1f}s"
    if minutes:
        return f"{minutes}m {seconds:.1f}s"
    return f"{seconds:.2f}s"

if __name__ == "__main__":
    start = time.perf_counter()
    main()
    runtime = time.perf_counter() - start
    print(f"\nRuntime: {pretty_time(runtime)}")
