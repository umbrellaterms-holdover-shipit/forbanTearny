from dataclasses import asdict, replace
from collections import deque
from .models import Concept, ConceptExtraction, Interpretation
from .llm import LLMError
from .questions import make_definition_question
from .theory import Theory
from .solver import Solver

class Session:
    def __init__(self, statement, translator, question_generator, question_limit=20, solver=None, *, concept_extractor):
        if question_limit < 1:
            raise ValueError("Question limit must be positive")
        self.statement = statement
        self.translator = translator
        self.question_generator = question_generator
        self.concept_extractor = concept_extractor
        self.question_limit = question_limit
        self.theory = Theory()
        self.solver = solver or Solver()
        self.history = []
        self.records = []
        self.concepts = {}  # Normalized text -> stable registry entry, in discovery order.
        self.definition_queue = deque()
        self.current_concept = None
        self.current_question = None
        self.unresolved = []
        self.retractions = []
        self.finished = False
        self.initialized = False
        self.last_solver_result = self.solver.check_consistency(self.theory)

    def context(self):
        conflicts = [asdict(a) for a in self.theory.assertions if a.id in self.last_solver_result.core]
        return {"original_statement": self.statement, "history": self.history,
                "interpretations": self.records, "concepts": [asdict(c) for c in self.concepts.values()],
                "definition_queue": [asdict(c) for c in self.pending_concepts()],
                "assertions": [asdict(a) for a in self.theory.assertions],
                "unresolved": self.unresolved, "solver": asdict(self.last_solver_result),
                "conflicts": conflicts, "retractions": self.retractions}

    def register_concepts(self, texts, source_id):
        for text in texts:
            normalized = " ".join(text.split()).casefold()
            if normalized not in self.concepts:
                concept = Concept(str(len(self.concepts) + 1), normalized, introduced_by=[source_id])
                self.concepts[normalized] = concept
                self.definition_queue.append(concept)
            elif source_id not in self.concepts[normalized].introduced_by:
                self.concepts[normalized].introduced_by.append(source_id)

    def pending_concepts(self):
        return [c for c in self.definition_queue if c.status == "UNDEFINED" and not c.declined]

    def next_undefined_concept(self):
        while self.definition_queue:
            concept = self.definition_queue.popleft()
            if concept.status == "UNDEFINED" and not concept.declined:
                concept.status = "IN_PROGRESS"
                return concept
        return None

    def _analyze(self, question, answer, initial=False):
        source_id = "initial" if initial else f"answer-{len(self.history) + 1}"
        notes = []
        try:
            extraction = self.concept_extractor.extract(question, answer, self)
        except LLMError as exc:
            extraction = ConceptExtraction([], False)
            notes.append(f"Concept extraction failed; original text retained: {exc}")
        concept = self.current_concept
        if concept is not None:
            if extraction.definition_provided:
                concept.definition = answer
                concept.definition_source = source_id
                concept.status = "DEFINED"
            else:
                concept.declined = True
                notes.append(f'Definition of "{concept.text}" remains unresolved; it will not be asked again.')
        self.register_concepts(extraction.concepts, source_id)
        try:
            result = self.translator.translate(question, answer, self)
        except LLMError as exc:
            result = Interpretation([], [], [answer], [])
            notes.append(f"Formal translation failed; definition and extracted concepts retained: {exc}")
        # Formalization cannot determine which terms are available for decomposition.
        result.concepts = extraction.concepts
        result.notes.extend(notes)
        self.record(question, answer, result, initial=initial, extraction=extraction)
        return result

    def initialize(self):
        if self.initialized:
            raise ValueError("Original statement already interpreted")
        result = self._analyze("What is your initial statement?", self.statement, initial=True)
        self.initialized = True
        return result

    def next_question(self):
        if not self.initialized or self.finished:
            raise ValueError("Session is not ready for a question")
        if self.current_question is not None:
            return self.current_question
        if self.last_solver_result.status == "CONTRADICTION":
            self.current_question = self.question_generator.generate(self)
        else:
            self.current_concept = self.next_undefined_concept()
            self.current_question = (make_definition_question(self.current_concept) if self.current_concept
                                     else self.question_generator.generate(self))
        return self.current_question

    def answer(self, question, answer):
        if not self.initialized or self.finished:
            raise ValueError("Session is not accepting answers")
        if question != self.current_question:
            raise ValueError("Answer must correspond to the current question")
        if not answer.strip():
            raise ValueError("Answer must not be empty")
        result = self._analyze(question, answer)
        self.current_concept = None
        self.current_question = None
        if len(self.history) >= self.question_limit:
            self.finished = True
        return result

    def record(self, question, answer, interpretation, initial=False, extraction=None):
        source_id = "initial" if initial else f"answer-{len(self.history) + 1}"
        interpretation.assertions = [replace(a, source_id=source_id, source_text=answer) for a in interpretation.assertions]
        interpretation.assertions = self.theory.add_many(interpretation.assertions)
        if not initial:
            entry = {"id": source_id, "question": question, "answer": answer}
            if self.current_concept:
                entry["concept_id"] = self.current_concept.id
            self.history.append(entry)
        self.records.append({"source_id": source_id, "question": question, "answer": answer,
                             "concept_id": self.current_concept.id if self.current_concept else None,
                             "concept_extraction": asdict(extraction) if extraction else None,
                             "interpretation": asdict(interpretation)})
        self.unresolved.extend({"source_id": source_id, "source_text": answer, "text": text} for text in interpretation.unrepresentable)
        self.check()

    def check(self):
        self.last_solver_result = self.solver.check_consistency(self.theory)
        return self.last_solver_result

    def retract(self, assertion_id):
        item = self.theory.retract(assertion_id)
        self.retractions.append(asdict(item))
        # A command can interrupt a definition prompt. Keep that term at the head
        # so it is not lost if the updated solver state changes question priority.
        if self.current_concept:
            self.current_concept.status = "UNDEFINED"
            self.definition_queue.appendleft(self.current_concept)
        self.current_concept = None
        self.current_question = None
        return self.check()

    def skip_definition(self):
        if self.current_concept is None:
            raise ValueError("There is no current definition question to skip")
        concept = self.current_concept
        concept.declined = True
        self.unresolved.append({"source_id": f"skip-{concept.id}", "source_text": "/skip",
                                "text": f'Definition declined: "{concept.text}"'})
        self.current_concept = None
        self.current_question = None

    def quit(self):
        self.finished = True
