import pytest
from meaning_interrogator.models import Assertion
from meaning_interrogator.theory import Theory
from meaning_interrogator.solver import Solver

def theory(*items):
    result = Theory()
    result.add_many(Assertion(*item) for item in items)
    return result

def test_empty():
    assert Solver().check_consistency(Theory()).status == "CONSISTENT"

@pytest.mark.parametrize("universal,existential", [("ALL", "SOME_NOT"), ("NONE", "SOME")])
def test_contradictions_and_core(universal, existential):
    t = theory((universal, "A", "B"), (existential, "A", "B"), ("ALL", "C", "D"))
    r = Solver().check_consistency(t)
    assert r.status == "CONTRADICTION"
    assert set(r.core) == {"1", "2"}
    t.retract("2")
    assert Solver().check_consistency(t).status == "CONSISTENT"

def test_implications_and_no_existence():
    s = Solver()
    t = theory(("ALL", "A", "B"), ("ALL", "B", "C"))
    before = list(t.assertions)
    assert s.test_assertion(t, Assertion("ALL", "A", "C")) == "ENTAILED"
    assert s.test_assertion(t, Assertion("ALL", "C", "A")) == "UNDETERMINED"
    assert s.test_assertion(t, Assertion("SOME", "A", "B")) == "UNDETERMINED"
    assert t.assertions == before

def test_separate_witnesses():
    t = theory(("NONE", "A", "B"), ("SOME", "A", "A"), ("SOME", "B", "B"))
    assert Solver().check_consistency(t).status == "CONSISTENT"

def test_extension_adds_witness():
    t = theory(("NONE", "A", "B"), ("SOME", "A", "A"))
    assert Solver().test_assertion(t, Assertion("SOME", "B", "B")) == "UNDETERMINED"

def test_multiword_and_symbol_collision():
    t = theory(("ALL", "track_0", "member_0_0"), ("SOME_NOT", "track_0", "member_0_0"))
    assert Solver().check_consistency(t).status == "CONTRADICTION"
    t = theory(("ALL", "human being", "living thing"))
    assert Solver().test_assertion(t, Assertion("ALL", "human being", "living thing")) == "ENTAILED"

def test_inconsistent():
    t = theory(("NONE", "A", "A"), ("SOME", "A", "A"))
    assert Solver().test_assertion(t, Assertion("ALL", "A", "B")) == "INCONSISTENT_THEORY"

def test_refuted():
    assert Solver().test_assertion(theory(("NONE", "A", "B")), Assertion("SOME", "A", "B")) == "REFUTED"
