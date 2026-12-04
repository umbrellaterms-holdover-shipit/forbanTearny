import os
import threading
import re
from difflib import SequenceMatcher
from datetime import datetime, timezone
from pathlib import Path
from forbantearny.config import project_root, resource_path
from uuid import uuid4

from dotenv import load_dotenv
from flask import Flask, jsonify, request, send_from_directory
from pydantic import ValidationError
from werkzeug.exceptions import HTTPException, Conflict
from jsonschema import Draft202012Validator, FormatChecker
from .models import Answer, Character, Equivalence, Question, Response, Run, GenerateCharacters, SuggestQuestions, NameRequest
from .names import NameLibrary, name_key
from .storage import GoogleSheetsRepository, JsonRepository
from .mailbox import DriveMailbox, LocalMailbox


def record(**fields):
    return {"id": str(uuid4()), "created_at": datetime.now(timezone.utc).isoformat(), **fields}


def create_app(config=None):
    load_dotenv()
    app = Flask(__name__)
    app.config.update(DATA_DIR=os.getenv("DATA_DIR", str(resource_path("data"))), STORAGE_BACKEND=os.getenv("STORAGE_BACKEND", "json"), BRIDGE_BACKEND=os.getenv("BRIDGE_BACKEND", "local"), MAX_CONTENT_LENGTH=8 * 1024 * 1024)
    app.config.update(config or {})
    name_library = NameLibrary(app.config.get("NAME_POOLS_PATH", resource_path("assets") / "datasets/character_name_pools.json"))
    app.extensions["name_library"] = name_library
    if app.config["STORAGE_BACKEND"] not in {"json", "google_sheets"}:
        raise ValueError("STORAGE_BACKEND must be json or google_sheets")
    if app.config["BRIDGE_BACKEND"] not in {"local", "google_drive"}:
        raise ValueError("BRIDGE_BACKEND must be local or google_drive")
    repo = GoogleSheetsRepository(os.getenv("GOOGLE_SPREADSHEET_ID", "")) if app.config["STORAGE_BACKEND"] == "google_sheets" else JsonRepository(app.config["DATA_DIR"])
    mailbox = DriveMailbox(os.getenv("GOOGLE_DRIVE_FOLDER_ID", "")) if app.config["BRIDGE_BACKEND"] == "google_drive" else LocalMailbox(str(Path(app.config["DATA_DIR"]) / "mailbox"))
    app.extensions["repository"] = repo
    lock = threading.RLock()

    @app.before_request
    def serialize():
        lock.acquire()

    @app.teardown_request
    def release(_):
        lock.release()

    def rows(table):
        return repo.read(table)

    def get(table, identifier):
        found = next((r for r in rows(table) if r["id"] == identifier), None)
        if found is None:
            from werkzeug.exceptions import NotFound
            raise NotFound(f"Unknown {table} ID: {identifier}")
        return found

    def save(table, value):
        current = rows(table)
        repo.write(table, [r for r in current if r["id"] != value["id"]] + [value])
        return value

    def parse(model):
        return model.model_validate(request.get_json()).model_dump(mode="json")

    def used_names():
        used = [c["name"] for c in rows("characters")]
        for table, field in (("requests", "character_proposals"), ("reflections", "proposals")):
            for item in rows(table):
                used.extend(p["name"] for p in item.get(field, []) if p.get("status") == "proposed")
        return used

    def named_proposals(proposals):
        used = used_names()
        result = []
        for proposal in proposals:
            chosen = name_library.choose(used)
            used.append(chosen["name"])
            result.append({**proposal, "name": chosen["name"], "name_locale": chosen["locale"], "status": "proposed"})
        return result

    def ensure_unique_name(name, exclude_id=None):
        if any(c["id"] != exclude_id and name_key(c["name"]) == name_key(name) for c in rows("characters")):
            raise Conflict("This name is already used in the population. Edit it or use Reroll Name.")

    @app.post("/api/names/random")
    def random_name():
        options = NameRequest.model_validate(request.get_json() or {}).model_dump()
        return jsonify(name_library.choose(used_names() + options["exclude_names"], options["locale"]))

    def order(ids):
        visited, active, result = set(), set(), []
        def visit(cid):
            get("characters", cid)
            if cid in active:
                raise ValueError("Lineage would introduce a cycle")
            if cid in visited:
                return
            active.add(cid)
            for edge in rows("lineage"):
                if edge["destination_id"] == cid:
                    visit(edge["source_id"])
            active.remove(cid)
            visited.add(cid)
            result.append(cid)
        for cid in ids:
            visit(cid)
        return result

    def create_character(data):
        ensure_unique_name(data["name"])
        sources = list(dict.fromkeys(data.pop("source_ids", [])))
        if (data["type"] == "meta") != bool(sources):
            raise ValueError("Metacharacters require sources; source characters cannot have sources")
        for cid in sources:
            get("characters", cid)
        item = record(**data, updated_at=datetime.now(timezone.utc).isoformat())
        save("characters", item)
        for cid in sources:
            save("lineage", record(destination_id=item["id"], source_id=cid))
        return item

    def add_answer(data):
        get("characters", data["character_id"])
        get("questions", data["question_id"])
        revisions = [a["revision"] for a in rows("answers") if a["character_id"] == data["character_id"] and a["question_id"] == data["question_id"]]
        return save("answers", record(**data, revision=max(revisions, default=0) + 1))

    @app.errorhandler(Exception)
    def error(exc):
        status = exc.code if isinstance(exc, HTTPException) else 400 if isinstance(exc, (ValueError, ValidationError)) else 500
        return jsonify(error={"code": status, "message": str(exc)}), status

    @app.get("/api/characters")
    def characters():
        return jsonify([{**c, "answer_count": len({a["question_id"] for a in rows("answers") if a["character_id"] == c["id"]}), "source_ids": [e["source_id"] for e in rows("lineage") if e["destination_id"] == c["id"]]} for c in rows("characters")])

    @app.post("/api/characters")
    def character_create():
        data = request.get_json()
        if isinstance(data, dict) and "name" not in data:
            data = {**data, "name": name_library.choose(used_names())["name"]}
        return jsonify(create_character(Character.model_validate(data).model_dump(mode="json"))), 201

    @app.get("/api/characters/<cid>")
    def character_get(cid):
        return jsonify(**get("characters", cid), sources=[get("characters", e["source_id"]) for e in rows("lineage") if e["destination_id"] == cid], answers=[a for a in rows("answers") if a["character_id"] == cid], equivalences=[e for e in rows("equivalences") if cid in (e["character_a_id"], e["character_b_id"])])

    @app.patch("/api/characters/<cid>")
    def character_edit(cid):
        item = get("characters", cid)
        changes = request.get_json()
        if set(changes) - {"name", "description", "image_path"}:
            raise ValueError("Only name, description, and image_path are editable; lineage is permanent")
        validated = Character.model_validate({**{k: item[k] for k in ("name", "description", "type", "image_path")}, **changes})
        if name_key(validated.name) != name_key(item["name"]):
            ensure_unique_name(validated.name, cid)
        item.update(validated.model_dump(exclude={"source_ids"}), updated_at=datetime.now(timezone.utc).isoformat())
        return jsonify(save("characters", item))

    @app.post("/api/uploads")
    def upload():
        file = request.files["file"]
        extension = Path(file.filename or "").suffix.lower()
        if extension not in {".png", ".jpg", ".jpeg", ".webp", ".gif"}:
            raise ValueError("Upload a PNG, JPG, WebP, or GIF image")
        directory = Path(app.config["DATA_DIR"]) / "uploads"
        directory.mkdir(parents=True, exist_ok=True)
        name = str(uuid4()) + extension
        file.save(directory / name)
        return jsonify(image_path=f"/uploads/{name}")

    @app.get("/uploads/<name>")
    def uploaded(name):
        return send_from_directory((Path(app.config["DATA_DIR"]) / "uploads").resolve(), name)

    @app.route("/api/questions", methods=["GET", "POST"])
    def questions():
        if request.method == "GET":
            return jsonify(rows("questions"))
        return jsonify(save("questions", record(**parse(Question)))), 201

    @app.route("/api/answers", methods=["GET", "POST"])
    def answers():
        if request.method == "POST":
            return jsonify(add_answer(parse(Answer))), 201
        return jsonify([a for a in rows("answers") if all(a.get(k) == v for k, v in request.args.items())])

    def dispatch(payload, completed=False):
        payload["instructions"] += " Names identify existing characters only; never infer personality or motivation from a name. For new source or meta proposals, omit name: the application independently assigns names after import. Do not invent names or let naming influence synthesis."
        payload["response_schema"] = Response.model_json_schema()
        payload["response_schema"]["properties"]["operation"] = {"const": payload["operation"], "type": "string"}
        payload["response_schema"]["properties"]["request_id"] = {"const": payload["request_id"], "type": "string", "format": "uuid"}
        item = record(payload=payload, status="completed" if completed else "pending", error=None)
        item["id"] = payload["request_id"]
        save("requests", item)
        if not completed:
            try:
                item.update(location=mailbox.send(payload), status="ready for processing")
            except Exception as exc:
                item.update(status="failed", error=str(exc))
            save("requests", item)
        return item

    def make_generation_request(operation, inputs):
        if operation == "create_characters":
            if not any(inputs[k] for k in ("movie_titles", "character_names", "descriptions")):
                raise ValueError("Provide movie titles, character names, or a description")
            characters = rows("characters")
            instructions = "Propose multiple source characters based on the supplied movies, reference character names, and descriptions. Return character_proposals, each with description, type source, and optional origin. Supplied character_names identify source material, not names for the new population. Preserve canonical identity and originating work in origin when known. Make descriptions useful for independent interrogation; do not invent unsupported canon. Avoid existing characters. Do not create meta proposals, answers, or questions. Proposals require human review."
        else:
            characters = [get("characters", cid) for cid in order(inputs["character_ids"])]
            instructions = "Return multiple question_proposals with text and a brief rationale. Questions should reveal differences or similarities in behavior and motivation among the selected characters. Prefer concrete dilemmas over personality scores. Avoid questions already in the library. Do not return character proposals, answers, or equivalences."
        return dispatch({"schema_version": 1, "request_id": str(uuid4()), "operation": operation, "inputs": inputs, "characters": characters, "context": {"existing_questions": rows("questions") if operation == "suggest_questions" else [], "lineage": rows("lineage") if operation == "suggest_questions" else []}, "instructions": instructions + " Use the attached response_schema; echo request_id and operation. Keep outputs compact."})

    def make_request(operation, run):
        if operation not in {"interrogate", "reflect", "synthesize", "compare"}:
            raise ValueError("Unsupported operation")
        ids = order(run["character_ids"])
        question = get("questions", run["question_id"])
        previous = [a for a in rows("answers") if a["question_id"] == question["id"] and a["character_id"] in ids]
        latest = {cid: max((a for a in previous if a["character_id"] == cid), key=lambda a: a["revision"], default=None) for cid in ids}
        missing = [cid for cid in ids if run["regenerate"] or latest[cid] is None]
        payload = {"schema_version": 1, "request_id": str(uuid4()), "operation": operation, "question": question, "characters": [get("characters", cid) for cid in run["character_ids"]], "context": {"sources": [get("characters", cid) for cid in ids], "lineage": [e for e in rows("lineage") if e["destination_id"] in ids], "previous_answers": previous, "history": [a for a in rows("answers") if a["character_id"] in ids], "resolution_order": ids, "required_answer_ids": missing}, "instructions": "Source characters answer independently, without awareness of one another. Resolve required answers in resolution_order, once per character. Composite answers must use their direct sources and their own history. Preserve motivations; do not average characters. Return the documented response JSON."}
        payload["instructions"] += " Match response_schema exactly, echo request_id and operation, and use the question ID. Interrogation returns exactly one answer per required_answer_ids entry, no proposals. Reflection/synthesis/comparison return a concise summary, structured findings, and zero or more meta proposals/equivalences, without answers. For each candidate provide a short relationship describing how behavior and motivation connect. Keep analysis, explanation, and principles brief; no long essays. Do not return character_proposals or question_proposals."
        return dispatch(payload, operation == "interrogate" and not missing)

    @app.post("/api/interrogations")
    def interrogation_create():
        run = parse(Run)
        bridge = make_request("interrogate", run)
        return jsonify(save("interrogations", record(**run, request_id=bridge["id"]))), 201

    @app.get("/api/interrogations/<identifier>")
    def interrogation_get(identifier):
        run = get("interrogations", identifier)
        return jsonify(**run, bridge=get("requests", run["request_id"]), answers=[a for a in rows("answers") if a["question_id"] == run["question_id"] and a["character_id"] in order(run["character_ids"])])

    @app.post("/api/bridge/requests")
    def bridge_create():
        body = dict(request.get_json())
        operation = body.pop("operation", "interrogate")
        if operation in {"create_characters", "suggest_questions"}:
            model = GenerateCharacters if operation == "create_characters" else SuggestQuestions
            return jsonify(make_generation_request(operation, model.model_validate(body).model_dump(mode="json"))), 201
        return jsonify(make_request(operation, Run.model_validate(body).model_dump(mode="json"))), 201

    @app.get("/api/bridge/requests/<identifier>")
    def bridge_get(identifier):
        return jsonify(get("requests", identifier))

    def import_response(item, raw):
        payload = item["payload"]
        if payload.get("response_schema"):
            errors = sorted(Draft202012Validator(payload["response_schema"], format_checker=FormatChecker()).iter_errors(raw), key=lambda e: str(e.path))
            if errors:
                raise ValueError("Response schema: " + "; ".join(f"{'/'.join(map(str, e.path)) or 'response'}: {e.message}" for e in errors[:3]))
        result = Response.model_validate(raw).model_dump(mode="json")
        # Preserve prose exactly; compact summaries are a display concern.
        result["analysis"] = raw.get("analysis", "")
        if result["request_id"] != item["id"] or result["operation"] != payload["operation"]:
            raise ValueError("Response request_id or operation does not match")
        if item["status"] == "completed":
            return item
        operation = result["operation"]
        if operation in {"create_characters", "suggest_questions"}:
            unexpected = ("answers", "proposals", "equivalences", "findings", "question_proposals" if operation == "create_characters" else "character_proposals")
            if any(result[k] for k in unexpected):
                raise ValueError("Response contains results for a different operation")
            key = "character_proposals" if operation == "create_characters" else "question_proposals"
            if len(result[key]) > payload["inputs"]["count"]:
                raise ValueError("Response exceeds the requested proposal count")
            item[key] = named_proposals(result[key]) if operation == "create_characters" else [{**p, "status": "proposed"} for p in result[key]]
            item.update(status="completed", error=None, response=result)
            return save("requests", item)
        if result["character_proposals"] or result["question_proposals"]:
            raise ValueError("Creation proposals require a generation request")
        allowed = payload["context"]["resolution_order"]
        for finding in result["findings"]:
            if not set(finding["character_ids"]).issubset(allowed):
                raise ValueError("Finding references an unexpected character")
        if result["operation"] == "interrogate":
            if result["proposals"] or result["equivalences"]:
                raise ValueError("Interrogation cannot create synthesis or equivalence proposals")
            ids = [a["character_id"] for a in result["answers"]]
            if len(ids) != len(set(ids)) or set(ids) != set(payload["context"]["required_answer_ids"]):
                raise ValueError("Return exactly one answer for each required_answer_id")
        elif result["answers"]:
            raise ValueError("Answers are only accepted for interrogation requests")
        for answer in result["answers"]:
            if answer["question_id"] != payload["question"]["id"] or answer["character_id"] not in allowed:
                raise ValueError("Answer references an unexpected question or character")
        for proposal in result["proposals"]:
            if not set(proposal["source_ids"]).issubset(allowed):
                raise ValueError("Proposal sources must belong to the request context")
        for equivalent in result["equivalences"]:
            validate_equivalence(equivalent)
        # Validate the entire response before persisting any domain records.
        for cid in allowed:
            for answer in result["answers"]:
                if answer["character_id"] == cid:
                    add_answer(answer)
        if result["operation"] != "interrogate":
            reflection = save("reflections", record(question_id=payload["question"]["id"], source_ids=[c["id"] for c in payload["characters"]], analysis=result["analysis"], summary=result["summary"], findings=result["findings"], proposals=named_proposals(result["proposals"]), request_id=item["id"]))
            item["reflection_id"] = reflection["id"]
        for equivalent in result["equivalences"]:
            save("equivalences", record(**{**equivalent, "status": "proposed"}))
        item.update(status="completed", error=None, response=result)
        return save("requests", item)

    @app.post("/api/bridge/refresh")
    def refresh():
        body = request.get_json() or {}
        selected = [get("requests", body["request_id"])] if body.get("request_id") else rows("requests")
        output = []
        for item in selected:
            if item["status"] == "completed":
                output.append(item)
                continue
            try:
                raw = body.get("response") if body.get("request_id") else None
                raw = raw if raw is not None else mailbox.receive(item["id"])
                if raw is not None:
                    item = import_response(item, raw)
            except Exception as exc:
                item.update(status="failed", error=str(exc))
                save("requests", item)
            output.append(item)
        return jsonify(output)

    @app.get("/api/bridge/export-pending")
    def export_pending():
        pending = [r["payload"] for r in rows("requests") if r["status"] != "completed"]
        return jsonify(schema_version=1, kind="character_lab_requests", requests=pending,
                       instructions="Process each request independently using its response_schema and original context. Return one JSON document: {\"schema_version\":1,\"responses\":[response, ...]}. Echo each request_id and operation. Order does not matter. Do not invent IDs or assume requests depend on other requests in this batch.")

    @app.post("/api/bridge/import")
    def import_batch():
        document = request.get_json()
        if isinstance(document, dict) and "request_id" in document:
            responses = [document]
        elif isinstance(document, list):
            responses = document
        elif isinstance(document, dict) and document.get("schema_version", 1) == 1:
            responses = document.get("responses")
        else:
            raise ValueError("Expected a version 1 batch document or a single response")
        if not isinstance(responses, list):
            raise ValueError("Batch document must contain a responses array")
        reports = []
        for index, raw in enumerate(responses):
            item = None
            identifier = raw.get("request_id") if isinstance(raw, dict) and isinstance(raw.get("request_id"), str) else None
            try:
                if not isinstance(identifier, str):
                    raise ValueError("Each response requires a request_id")
                item = get("requests", identifier)
                duplicate = item["status"] == "completed"
                item = import_response(item, raw)
                reports.append({"index": index, "request_id": identifier, "operation": item["payload"]["operation"], "status": "duplicate" if duplicate else "imported", "request_status": item["status"]})
            except Exception as exc:
                if item is not None and item["status"] != "completed":
                    item.update(status="failed", error=str(exc))
                    save("requests", item)
                reports.append({"index": index, "request_id": identifier, "status": "failed", "error": str(exc)})
        return jsonify(results=reports, imported=sum(r["status"] == "imported" for r in reports), duplicates=sum(r["status"] == "duplicate" for r in reports), failed=sum(r["status"] == "failed" for r in reports))

    def normalized(text):
        return " ".join(re.sub(r"[^\w\s]", " ", text.casefold()).split())

    def likely_duplicates(proposal):
        key = normalized(proposal["name"])
        description = normalized(proposal.get("description", ""))
        matches = []
        for character in rows("characters"):
            other = normalized(character["name"])
            name_match = key == other or SequenceMatcher(None, key, other).ratio() >= 0.86
            tokens = set(key.split()), set(other.split())
            name_match = name_match or (min(len(key), len(other)) >= 4 and (tokens[0] <= tokens[1] or tokens[1] <= tokens[0]))
            if name_match or (len(description) >= 30 and description == normalized(character["description"])):
                matches.append({"id": character["id"], "name": character["name"], "reason": "Similar name" if name_match else "Identical description"})
        return matches

    @app.post("/api/bridge/requests/<identifier>/proposals/<kind>/<int:index>")
    def generation_review(identifier, kind, index):
        item = get("requests", identifier)
        key = {"characters": "character_proposals", "questions": "question_proposals"}.get(kind)
        proposals = item.get(key, []) if key else []
        if index < 0 or index >= len(proposals):
            raise ValueError("Unknown proposal")
        proposal = proposals[index]
        body = request.get_json()
        if proposal["status"] != "proposed":
            raise ValueError("Proposal has already been reviewed")
        if body.get("action") == "reroll_name" and kind == "characters":
            chosen = name_library.choose(used_names())
            proposal.update(name=chosen["name"], name_locale=chosen["locale"])
        elif body.get("action") == "reject":
            proposal["status"] = "rejected"
        elif body.get("action") == "accept":
            edits = body.get("edits", {})
            permitted = {"name", "description", "image_path", "origin"} if kind == "characters" else {"text", "rationale"}
            if not isinstance(edits, dict) or set(edits) - permitted:
                raise ValueError("Unsupported proposal edits")
            if kind == "characters":
                data = Character.model_validate({**{k: proposal[k] for k in Character.model_fields}, **{k: v for k, v in edits.items() if k != "origin"}}).model_dump(mode="json")
                duplicates = likely_duplicates(data)
                if duplicates and body.get("allow_duplicate") is not True:
                    return jsonify(error={"code": 409, "message": "Likely duplicate: edit the name or explicitly accept as a separate character", "duplicates": duplicates}), 409
                character = create_character(data)
                if data["name"] != proposal["name"]:
                    proposal.pop("name_locale", None)
                proposal.update(edits)
                proposal.update(status="accepted", character_id=character["id"])
            else:
                data = Question.model_validate({"text": edits.get("text", proposal["text"])}).model_dump()
                existing = next((q for q in rows("questions") if normalized(q["text"]) == normalized(data["text"])), None)
                question = existing or save("questions", record(**data))
                proposal.update(edits)
                proposal.update(status="accepted", question_id=question["id"], reused=bool(existing))
        else:
            raise ValueError("Action must be accept, reject, or reroll_name for a character")
        return jsonify(save("requests", item))

    @app.post("/api/reflections")
    def reflection_create():
        return jsonify(make_request("reflect", parse(Run))), 201

    @app.get("/api/reflections")
    def reflections_list():
        return jsonify(rows("reflections"))

    @app.get("/api/reflections/<identifier>")
    def reflection_get(identifier):
        return jsonify(get("reflections", identifier))

    @app.post("/api/reflections/<identifier>/proposals/<int:index>")
    def proposal_review(identifier, index):
        reflection = get("reflections", identifier)
        if index < 0 or index >= len(reflection["proposals"]):
            raise ValueError("Unknown proposal")
        proposal = reflection["proposals"][index]
        if proposal["status"] != "proposed":
            raise ValueError("Proposal has already been reviewed")
        body = request.get_json()
        if body.get("action") == "reroll_name":
            chosen = name_library.choose(used_names())
            proposal.update(name=chosen["name"], name_locale=chosen["locale"])
        elif body.get("action") == "accept":
            data = {k: proposal[k] for k in ("name", "description", "type", "image_path", "source_ids")}
            data.update(body.get("edits", {}))
            character = create_character(Character.model_validate(data).model_dump(mode="json"))
            if data["name"] != proposal["name"]:
                proposal.pop("name_locale", None)
            proposal.update({k: data[k] for k in ("name", "description", "image_path")})
            proposal.update(status="accepted", character_id=character["id"])
        elif body.get("action") == "reject":
            proposal["status"] = "rejected"
        else:
            raise ValueError("Action must be accept, reject, or reroll_name")
        return jsonify(save("reflections", reflection))

    def validate_equivalence(data):
        get("characters", data["character_a_id"])
        get("characters", data["character_b_id"])
        if data["character_a_id"] == data["character_b_id"]:
            raise ValueError("Choose two different characters")

    @app.route("/api/equivalences", methods=["GET", "POST"])
    def equivalences():
        if request.method == "GET":
            return jsonify(rows("equivalences"))
        data = parse(Equivalence)
        validate_equivalence(data)
        return jsonify(save("equivalences", record(**data))), 201

    @app.patch("/api/equivalences/<identifier>")
    def equivalence_review(identifier):
        item = get("equivalences", identifier)
        changes = request.get_json()
        data = Equivalence.model_validate({**{k: item[k] for k in Equivalence.model_fields}, **changes}).model_dump(mode="json")
        validate_equivalence(data)
        return jsonify(save("equivalences", {**item, **data}))

    @app.post("/api/lineage")
    def lineage_create():
        body = request.get_json()
        destination, source = body["destination_id"], body["source_id"]
        if get("characters", destination)["type"] != "meta":
            raise ValueError("Destination must be a metacharacter")
        if destination in order([source]):
            raise ValueError("Lineage would introduce a cycle")
        existing = next((e for e in rows("lineage") if e["destination_id"] == destination and e["source_id"] == source), None)
        return jsonify(existing or save("lineage", record(destination_id=destination, source_id=source)))

    @app.get("/api/requests")
    def requests_list():
        result = rows("requests")
        for item in result:
            for proposal in item.get("character_proposals", []):
                if proposal["status"] == "proposed":
                    proposal["likely_duplicates"] = likely_duplicates(proposal)
        return jsonify(result)

    @app.get("/")
    @app.get("/<path:path>")
    def frontend(path="index.html"):
        if path.startswith("api/"):
            from werkzeug.exceptions import NotFound
            raise NotFound("Unknown API endpoint")
        dist = project_root() / "apps/character_lab/frontend/dist"
        return send_from_directory(dist, path if (dist / path).is_file() else "index.html")

    return app


if __name__ == "__main__":
    create_app().run(port=5000, debug=True)
