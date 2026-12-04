import z3
from .models import Assertion, SolverResult

NEGATION = {"ALL": "SOME_NOT", "NONE": "SOME", "SOME": "NONE", "SOME_NOT": "ALL"}

class Solver:
    def __init__(self, timeout_ms=5000):
        if timeout_ms <= 0:
            raise ValueError("Solver timeout must be positive")
        self.timeout_ms = timeout_ms

    def _check(self, assertions):
        solver = z3.Solver()
        solver.set(timeout=self.timeout_ms)
        count = max(1, sum(a.operator in {"SOME", "SOME_NOT"} for a in assertions))
        concepts = sorted({c for a in assertions for c in (a.left, a.right)})
        membership = {c: [z3.Bool(f"member_{i}_{j}") for j in range(count)] for i, c in enumerate(concepts)}
        labels = {}
        for i, a in enumerate(assertions):
            pairs = zip(membership[a.left], membership[a.right])
            if a.operator == "ALL":
                formula = z3.And([z3.Implies(x, y) for x, y in pairs])
            elif a.operator == "NONE":
                formula = z3.And([z3.Not(z3.And(x, y)) for x, y in pairs])
            elif a.operator == "SOME":
                formula = z3.Or([z3.And(x, y) for x, y in pairs])
            else:
                formula = z3.Or([z3.And(x, z3.Not(y)) for x, y in pairs])
            label = f"track_{i}"
            labels[label] = a.id
            solver.assert_and_track(formula, z3.Bool(label))
        result = solver.check()
        if result == z3.sat:
            return SolverResult("CONSISTENT")
        if result == z3.unsat:
            return SolverResult("CONTRADICTION", [labels[str(x)] for x in solver.unsat_core()])
        return SolverResult("UNKNOWN", reason=solver.reason_unknown())

    def check_consistency(self, theory):
        return self._check(theory.assertions)

    def test_assertion(self, theory, assertion):
        base = self.check_consistency(theory)
        if base.status == "CONTRADICTION":
            return "INCONSISTENT_THEORY"
        if base.status == "UNKNOWN":
            return "UNKNOWN"
        negated = Assertion(NEGATION[assertion.operator], assertion.left, assertion.right)
        negative = self._check([*theory.assertions, negated])
        if negative.status == "CONTRADICTION":
            return "ENTAILED"
        positive = self._check([*theory.assertions, assertion])
        if positive.status == "CONTRADICTION":
            return "REFUTED"
        if "UNKNOWN" in {negative.status, positive.status}:
            return "UNKNOWN"
        return "UNDETERMINED"

def check_consistency(theory):
    return Solver().check_consistency(theory)

def test_assertion(theory, assertion):
    return Solver().test_assertion(theory, assertion)
