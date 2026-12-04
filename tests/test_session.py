from meaning_interrogator.models import Assertion, Interpretation, ConceptExtraction
from meaning_interrogator.session import Session
from meaning_interrogator.cli import command

class FakeTranslator:
    def __init__(self):
        self.calls = []
    def translate(self, question, answer, context):
        self.calls.append((question, answer, context.context()))
        operator = "ALL" if not context.initialized else "SOME_NOT"
        return Interpretation(["A", "B"], [Assertion(operator, "A", "B")], [], [])

class FakeQuestions:
    def generate(self, session):
        return "Are any A not B?"

class FakeExtractor:
    def extract(self, question, answer, context):
        return ConceptExtraction(["A", "B"] if not context.initialized else [], False)

def test_complete_session():
    translator = FakeTranslator()
    session = Session("Every A is B", translator, FakeQuestions(), question_limit=2, concept_extractor=FakeExtractor())
    session.initialize()
    assert translator.calls[0][1] == session.statement
    assert session.last_solver_result.status == "CONSISTENT"
    question = session.next_question()
    session.answer(question, "Yes")
    assert session.history == [{"id": "answer-1", "question": question, "answer": "Yes", "concept_id": "1"}]
    assert len(session.theory.assertions) == 2
    assert session.last_solver_result.status == "CONTRADICTION"
    assert {a["source_text"] for a in session.context()["conflicts"]} == {"Every A is B", "Yes"}
    session.retract("2")
    assert session.last_solver_result.status == "CONSISTENT"
    assert len(session.records) == 2
    session.quit()
    assert session.finished

def test_limit_and_commands(capsys):
    session = Session("Every A is B", FakeTranslator(), FakeQuestions(), question_limit=1, concept_extractor=FakeExtractor())
    session.initialize()
    for cmd in ["/state", "/concepts", "/assertions", "/unresolved", "/history", "/check", "/help", "/retract nonexistent"]:
        command(session, cmd)
    assert not session.history
    session.answer(session.next_question(), "Yes")
    assert session.finished
    command(session, "/retract 2")
    assert session.last_solver_result.status == "CONSISTENT"
    assert "No active assertion" in capsys.readouterr().out
