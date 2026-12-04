import json
import pytest
from meaning_interrogator.llm import LLMError
from meaning_interrogator.translator import Translator
from meaning_interrogator.session import Session
from meaning_interrogator.models import ConceptExtraction

class FakeExtractor:
    def extract(self, question, answer, context):
        return ConceptExtraction([], False)

class FakeClient:
    attempts = 3
    def __init__(self, responses):
        self.responses = iter(responses)
        self.calls = []
    def complete(self, instructions, payload):
        self.calls.append(payload)
        return next(self.responses)

def response(assertions=None, unresolved=None, notes=None):
    return json.dumps({"concepts": ["man", "person"], "assertions": assertions or [], "unrepresentable": unresolved or [], "notes": notes or []})

def test_valid_and_provenance():
    client = FakeClient([response([{"operator": "ALL", "left": "man", "right": "person"}])])
    session = Session("Every man is a person", Translator(client), None, concept_extractor=FakeExtractor())
    session.initialize()
    a = session.theory.assertions[0]
    assert (a.operator, a.source_id, a.source_text) == ("ALL", "initial", session.statement)

@pytest.mark.parametrize("bad", ['not JSON', '{}', response([{"operator": "OWNS", "left": "man", "right": "car"}]), '{"concepts":[],"assertions":null,"unrepresentable":[],"notes":[]}'])
def test_invalid_bounded(bad):
    client = FakeClient([bad] * 3)
    session = Session("test", Translator(client), None, concept_extractor=FakeExtractor())
    with pytest.raises(LLMError):
        session.translator.translate("Initial statement?", session.statement, session)
    assert len(client.calls) == 3
    assert not session.theory.assertions

def test_unrepresentable_and_ambiguity():
    client = FakeClient([response(unresolved=["Every man owns a car", "Ambiguous meaning of their"], notes=["Needs clarification"])])
    session = Session("Every man owns a car", Translator(client), None, concept_extractor=FakeExtractor())
    session.initialize()
    assert not session.theory.assertions
    assert session.unresolved[0]["text"] == "Every man owns a car"

def test_retry_success():
    client = FakeClient(['{}', response()])
    session = Session("test", Translator(client), None, concept_extractor=FakeExtractor())
    session.initialize()
    assert len(client.calls) == 2
