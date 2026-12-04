import json
import pytest
from meaning_interrogator.concepts import ConceptExtractor, validate
from meaning_interrogator.translator import Translator
from meaning_interrogator.session import Session
from meaning_interrogator.models import Assertion
from meaning_interrogator.llm import LLMError
from meaning_interrogator.cli import command

class ScriptedClient:
    """Dispatch the two independent LLM stages by their explicit payloads."""
    attempts = 1
    def __init__(self, script):
        self.script = script
        self.calls = []

    def complete(self, instructions, payload):
        stage = "extraction" if "text" in payload else "translation"
        text = payload["text"] if stage == "extraction" else payload["answer"]
        self.calls.append((stage, text, payload))
        value = self.script[text][stage]
        if isinstance(value, Exception):
            raise value
        return json.dumps(value)

class Fallback:
    def __init__(self):
        self.calls = []
    def generate(self, session):
        self.calls.append(session.context())
        return "Can you clarify the conflicting claims?" if session.last_solver_result.core else "Is there anything else to clarify?"

def analysis(concepts, assertions=(), unresolved=(), provided=True):
    return {"extraction": {"concepts": concepts, "definition_provided": provided},
            "translation": {"concepts": [], "assertions": [dict(operator=op, left=a, right=b) for op, a, b in assertions],
                            "unrepresentable": list(unresolved), "notes": []}}

def make_session(statement, script, limit=20):
    client = ScriptedClient(script)
    fallback = Fallback()
    session = Session(statement, Translator(client), fallback, limit, concept_extractor=ConceptExtractor(client))
    session.initialize()
    return session, client, fallback

def pending(session):
    return [c.text for c in session.pending_concepts()]

def test_recursive_fifo_and_independent_concepts():
    original = "Men treat their cars like they treat their women."
    definition = "  A male person.  "
    behavior = "To behave towards something in a certain way."
    script = {
        original: analysis(["man", "treat", "car", "woman"], unresolved=[original], provided=False),
        definition: analysis(["male", "person"], [("ALL", "man", "male"), ("ALL", "man", "person")]),
        behavior: analysis(["behave", "something", "way"], unresolved=[behavior]),
    }
    session, client, fallback = make_session(original, script)
    assert not session.theory.assertions
    assert pending(session) == ["man", "treat", "car", "woman"]
    question = session.next_question()
    assert question == 'What do you mean by "man"?'
    assert session.concepts["man"].status == "IN_PROGRESS"
    assert session.next_question() == question  # Same pending prompt, not another pop.
    session.answer(question, definition)
    man = session.concepts["man"]
    assert man.definition == definition
    assert man.status == "DEFINED"
    assert man.introduced_by == ["initial"]
    assert man.definition_source == "answer-1"
    assert session.concepts["male"].introduced_by == ["answer-1"]
    assert pending(session) == ["treat", "car", "woman", "male", "person"]
    assert len(session.theory.assertions) == 2
    assert session.solver.test_assertion(session.theory, Assertion("ALL", "male", "man")) == "UNDETERMINED"
    assert all(a.source_text == definition for a in session.theory.assertions)
    question = session.next_question()
    assert question == 'What do you mean by "treat"?'
    session.answer(question, behavior)
    assert session.concepts["treat"].status == "DEFINED"
    assert session.concepts["treat"].definition == behavior
    assert session.records[-1]["interpretation"]["assertions"] == []
    assert session.records[-1]["concept_extraction"]["concepts"] == ["behave", "something", "way"]
    assert session.unresolved[-1]["text"] == behavior
    assert pending(session) == ["car", "woman", "male", "person", "behave", "something", "way"]
    assert session.next_question() == 'What do you mean by "car"?'
    assert not fallback.calls
    assert [stage for stage, _, _ in client.calls] == ["extraction", "translation"] * 3

def test_circular_definitions_deduplicate_and_end_queue():
    session, _, fallback = make_session("person", {
        "person": analysis([" Person ", "PERSON"], provided=False),
        "A human": analysis(["human", "person", "HUMAN"]),
        "A person": analysis(["person", "human"]),
    })
    assert len(session.concepts) == 1
    session.answer(session.next_question(), "A human")
    assert pending(session) == ["human"]
    session.answer(session.next_question(), "A person")
    assert not pending(session)
    assert len(session.concepts) == 2
    assert all(c.status == "DEFINED" for c in session.concepts.values())
    assert session.last_solver_result.status == "CONSISTENT"
    assert session.concepts["person"].introduced_by == ["initial", "answer-1", "answer-2"]
    assert session.next_question() == "Is there anything else to clarify?"
    assert len(fallback.calls) == 1

def test_relations_multiword_and_no_automatic_merging():
    session, _, fallback = make_session("ownership and belonging to", {
        "ownership and belonging to": analysis(["ownership", "belonging to", "being in a relationship with"], provided=False),
        "Having the right to control something": analysis(["right", "control"], unresolved=["Having the right to control something"]),
    })
    session.answer(session.next_question(), "Having the right to control something")
    assert session.concepts["ownership"].status == "DEFINED"
    assert pending(session) == ["belonging to", "being in a relationship with", "right", "control"]
    assert session.next_question() == 'What do you mean by "belonging to"?'
    assert not fallback.calls

def test_declined_definition_not_requeued():
    session, _, fallback = make_session("man and person", {
        "man and person": analysis(["man", "person"], provided=False),
        "I don't know": analysis([], unresolved=["Cannot define man"], provided=False),
        "A man": analysis(["man"]),
    })
    session.answer(session.next_question(), "I don't know")
    assert session.concepts["man"].status == "IN_PROGRESS"
    assert session.concepts["man"].declined
    assert session.concepts["man"].definition is None
    assert session.next_question() == 'What do you mean by "person"?'
    session.answer(session.next_question(), "A man")
    assert not pending(session)
    session.next_question()
    assert len(fallback.calls) == 1

def test_translation_failure_keeps_definition_and_new_terms():
    definition = "A male person"
    broken = analysis(["male", "person"])
    broken["translation"] = LLMError("Unavailable")
    initial_broken = analysis(["man"], provided=False)
    initial_broken["translation"] = LLMError("Unavailable")
    session, _, _ = make_session("man", {"man": initial_broken, definition: broken})
    assert pending(session) == ["man"]
    result = session.answer(session.next_question(), definition)
    assert session.concepts["man"].definition == definition
    assert session.concepts["man"].status == "DEFINED"
    assert pending(session) == ["male", "person"]
    assert any("Formal translation failed" in note for note in result.notes)
    assert session.unresolved[-1]["source_text"] == definition
    assert len(session.history) == 1

def test_contradiction_priority_and_retraction_preserve_queue():
    session, _, fallback = make_session("Every man is male", {
        "Every man is male": analysis(["man", "male"], [("ALL", "man", "male")], provided=False),
        "Some men aren't male": analysis(["man", "male"], [("SOME_NOT", "man", "male")]),
    })
    session.answer(session.next_question(), "Some men aren't male")
    assert session.last_solver_result.status == "CONTRADICTION"
    assert session.next_question() == "Can you clarify the conflicting claims?"
    assert len(fallback.calls) == 1
    assert pending(session) == ["male"]
    session.retract("2")
    assert session.next_question() == 'What do you mean by "male"?'
    # Retraction during a normal definition prompt must not lose the selected term.
    session.retract("1")
    assert pending(session) == ["male"]
    assert session.next_question() == 'What do you mean by "male"?'

def test_inspection_skip_and_limit(capsys):
    session, _, _ = make_session("man and treat", {
        "man and treat": analysis(["man", "treat"], provided=False),
        "A person": analysis(["person"]),
    }, limit=1)
    session.next_question()
    assert command(session, "/skip")
    assert session.concepts["man"].declined
    assert not session.history
    session.answer(session.next_question(), "A person")
    assert session.finished
    for text in ("/concepts", "/queue", "/state", "/unresolved", "/history"):
        command(session, text)
    output = capsys.readouterr().out
    assert "Concepts: 3" in output
    assert "Defined: 1" in output
    assert "Undefined: 1" in output
    assert "In Progress: 1" in output
    assert "Pending definitions:\n  person" in output
    assert "treat  DEFINED  A person" in output
    assert "declined/deferred" in output
    assert "formalized subset only" in output
    with pytest.raises(ValueError, match="not ready"):
        session.next_question()

@pytest.mark.parametrize("bad", [{}, {"concepts": [], "definition_provided": "yes"}, {"concepts": [None], "definition_provided": False}])
def test_concept_extraction_validation(bad):
    with pytest.raises(ValueError):
        validate(bad)

def test_example_terminal_session(monkeypatch, capsys, tmp_path):
    from meaning_interrogator import cli
    statement = "Men treat their cars like they treat their women."
    definition = "  A male person.  "
    behavior = "To behave towards something in a certain way."
    client = ScriptedClient({
        statement: analysis(["man", "treat", "car", "woman"], unresolved=[statement], provided=False),
        definition: analysis(["male", "person"], [("ALL", "man", "male"), ("ALL", "man", "person")]),
        behavior: analysis(["behave", "something", "way"], unresolved=[behavior]),
    })
    answers = iter([statement, definition, "/queue", behavior, "/concepts", "/quit"])
    settings_path = cli.Path.cwd() / "settings.py"
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(cli, "OpenRouterClient", lambda *args: client)
    monkeypatch.setattr("builtins.input", lambda prompt: next(answers))
    monkeypatch.setattr("sys.argv", ["meaning-interrogator", "--settings", str(settings_path)])
    assert cli.main() == 0
    output = capsys.readouterr().out
    questions = ['What do you mean by "man"?', 'What do you mean by "treat"?', 'What do you mean by "car"?']
    positions = [output.index(question) for question in questions]
    assert positions == sorted(positions)
    assert "ALL(man, male)" in output
    assert "ALL(man, person)" in output
    assert "man  DEFINED    A male person.  " in output
    assert "treat  DEFINED  To behave towards something in a certain way." in output
    transcript = next((tmp_path / "data").glob("*.log")).read_text(encoding="utf-8")
    assert ">   A male person.  \n" in transcript

def test_extraction_failure_does_not_block_formalization():
    script = analysis([], [("ALL", "man", "person")], provided=False)
    script["extraction"] = LLMError("Concept response unavailable")
    session, _, _ = make_session("Every man is a person", {"Every man is a person": script})
    assert session.initialized
    assert len(session.theory.assertions) == 1
    assert "Concept extraction failed" in session.records[0]["interpretation"]["notes"][0]
    assert session.records[0]["answer"] == "Every man is a person"
