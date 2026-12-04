from forbantearny.config import resource_path
import argparse
import json
import sys
from contextlib import redirect_stdout, redirect_stderr
from datetime import datetime
from pathlib import Path
from .console import Tee, read_response
from .llm import LLMError, OpenRouterClient, load_settings
from .translator import Translator
from .concepts import ConceptExtractor
from .questions import QuestionGenerator
from .session import Session
from .solver import Solver

HELP = "/state /concepts /queue /assertions /unresolved /history /check /retract ID /skip /quit /help"

def display_solver(session):
    result = session.last_solver_result
    print(f"Solver: {result.status} (formalized subset only)")
    if result.reason:
        print(result.reason)
    for a in session.theory.assertions:
        if a.id in result.core:
            print(f"  Conflict #{a.id}: {a.operator}({a.left}, {a.right})\n    From [{a.source_id}]: {a.source_text}")

def display_interpretation(result, session):
    print("Interpretation:")
    if session.records[-1]["concept_id"]:
        concept = next(c for c in session.concepts.values() if c.id == session.records[-1]["concept_id"])
        if concept.status == "DEFINED":
            print(f"  Stored definition: {concept.text} = {concept.definition!r}")
    print("  Concepts: " + (", ".join(result.concepts) or "None"))
    if not result.assertions:
        print("  Logical assertions: None representable in the current logic.")
    for a in result.assertions:
        print(f"  #{a.id}: {a.operator}({a.left}, {a.right})")
    for text in result.unrepresentable:
        print(f"  Unresolved: {text}")
    for text in result.notes:
        print(f"  Note: {text}")

def command(session, text):
    parts = text.split()
    name = parts[0].lower()
    if name in {"/quit", "/help", "/state", "/concepts", "/queue", "/skip", "/assertions", "/unresolved", "/history", "/check"} and len(parts) != 1:
        print("This command takes no arguments.")
    elif name == "/quit":
        session.quit()
    elif name == "/help":
        print(HELP)
    elif name == "/state":
        print(f"Answers: {len(session.history)}/{session.question_limit}")
        print(f"Concepts: {len(session.concepts)}")
        for status in ("DEFINED", "UNDEFINED", "IN_PROGRESS"):
            print(f"{status.replace('_', ' ').title()}: {sum(c.status == status for c in session.concepts.values())}")
        print(f"Formal assertions: {len(session.theory.assertions)}")
        print(f"Unrepresentable statements: {len(session.unresolved)}")
        display_solver(session)
    elif name == "/concepts":
        print("ID  Concept  Status  Definition  Introduced by")
        for c in session.concepts.values():
            status = c.status + (" (declined/deferred)" if c.declined else "")
            print(f"{c.id}  {c.text}  {status}  {c.definition if c.definition is not None else '-'}  {', '.join(c.introduced_by)}")
    elif name == "/queue":
        print("Pending definitions:")
        for c in session.pending_concepts():
            print(f"  {c.text}")
        if not session.pending_concepts():
            print("  None")
    elif name == "/skip":
        try:
            session.skip_definition()
            print("Definition left unresolved; moving on.")
            return True
        except ValueError as exc:
            print(exc)
    elif name in {"/assertions", "/unresolved", "/history"}:
        value = session.context()[{"/assertions": "assertions", "/unresolved": "unresolved", "/history": "history"}[name]]
        print(json.dumps(value, indent=2, ensure_ascii=False))
    elif name == "/check":
        session.check()
        display_solver(session)
    elif name in {"/retract", "retract"}:
        try:
            if len(parts) != 2:
                raise ValueError("Usage: /retract ID")
            session.retract(parts[1])
            display_solver(session)
            return True
        except ValueError as exc:
            print(exc)
    else:
        print("Unknown command. " + HELP)
    return False

def main():
    try:
        directory = resource_path("data")
        directory.mkdir(parents=True, exist_ok=True)
        path = directory / f"console-{datetime.now():%Y%m%d-%H%M%S-%f}.log"
        logfile = path.open("x", encoding="utf-8")
    except OSError as exc:
        print(f"Error: Could not create console log: {exc}", file=sys.stderr)
        return 1
    with logfile, redirect_stdout(Tee(sys.stdout, logfile)), redirect_stderr(Tee(sys.stderr, logfile)):
        return _main(logfile)

def _main(logfile):
    parser = argparse.ArgumentParser(description="Recursively interrogate meaning using OpenRouter and Z3")
    parser.add_argument("--settings", help="Path to settings.py (default: current directory)")
    parser.add_argument("--question-limit", type=int)
    args = parser.parse_args()
    try:
        settings, directory = load_settings(args.settings)
        limit = args.question_limit if args.question_limit is not None else settings.QUESTION_LIMIT
        if limit < 1:
            raise ValueError("Question limit must be positive")
        client = OpenRouterClient(settings, directory)
        print("Enter a statement (or /quit):")
        statement = read_response(logfile)
        while not statement.strip():
            statement = read_response(logfile)
        if statement.strip() == "/quit":
            return 0
        session = Session(statement, Translator(client), QuestionGenerator(client), limit, Solver(settings.SOLVER_TIMEOUT_MS),
                          concept_extractor=ConceptExtractor(client))
        display_interpretation(session.initialize(), session)
        display_solver(session)
        print(HELP)
        while not session.finished:
            question = session.next_question()
            print(f"\nQuestion {len(session.history) + 1}: {question}")
            while not session.finished:
                answer = read_response(logfile)
                if not answer.strip():
                    continue
                if answer.lstrip().startswith("/") or answer.split()[0] == "retract":
                    changed = command(session, answer)
                    if changed:
                        break  # Generate a question using the updated theory.
                    continue
                try:
                    result = session.answer(question, answer)
                except LLMError as exc:
                    print(f"Error: {exc}\nAnswer was not recorded; you can try again.")
                    continue
                display_interpretation(result, session)
                display_solver(session)
                break
        print("Session ended.")
        return 0
    except (EOFError, KeyboardInterrupt):
        print("\nSession ended.")
        return 0
    except (LLMError, ValueError, OSError) as exc:
        print(f"Error: {exc}")
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
