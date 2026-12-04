import os
import re
import hashlib
from pathlib import Path

import requests
from flask import jsonify, request
from jinja2 import Environment, StrictUndefined

from flowtext.storage import KEY_FILE
from flowtext.workspace import WorkspaceError, find_workspace, list_workspace, read_workspace, write_workspace
from flowtext import workspace as workspace_module

from flowtext.archive_search import (
    ArchiveError,
    DEFAULT_ARCHIVE,
    MAX_LIMIT,
    MAX_QUERY_LENGTH,
    MAX_TERMS,
    query_terms,
    search_archive,
)


DEFAULT_VAULT = Path(r"C:\Users\Admin\Documents\Corbimimateryiam")

SEARCH_STOPWORDS = {
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "but",
    "by",
    "for",
    "from",
    "how",
    "i",
    "in",
    "is",
    "it",
    "of",
    "on",
    "or",
    "that",
    "the",
    "this",
    "to",
    "was",
    "what",
    "when",
    "where",
    "which",
    "who",
    "why",
    "with",
    "you",
    "your",
}

JINJA = Environment(undefined=StrictUndefined)


def register_transforms(app):
    app.add_url_rule("/transform/has-tag", "has_tag_transform", has_tag_transform, methods=["POST"])
    app.add_url_rule("/transform/gate", "gate_transform", gate_transform, methods=["POST"])
    app.add_url_rule("/transform/first-novel", "first_novel_transform", first_novel_transform, methods=["POST"])
    app.add_url_rule("/transform/rolling-memory", "rolling_memory_transform", rolling_memory_transform, methods=["POST"])
    app.add_url_rule("/transform/workspace-sample", "workspace_sample_transform", workspace_sample_transform, methods=["POST"])
    app.add_url_rule(
        "/transform/llm",
        "llm_transform",
        llm_transform,
        methods=["POST"],
    )
    app.add_url_rule(
        "/transform/llm-novel",
        "llm_novel_transform",
        llm_novel_transform,
        methods=["POST"],
    )
    app.add_url_rule(
        "/transform/filesearch",
        "filesearch_transform",
        filesearch_transform,
        methods=["POST"],
    )
    app.add_url_rule(
        "/transform/archive-search",
        "archive_search_transform",
        archive_search_transform,
        methods=["POST"],
    )
    app.add_url_rule("/transform/workspace-list", "workspace_list_transform", workspace_list_transform, methods=["POST"])
    app.add_url_rule("/transform/workspace-read", "workspace_read_transform", workspace_read_transform, methods=["POST"])
    app.add_url_rule("/transform/workspace-find", "workspace_find_transform", workspace_find_transform, methods=["POST"])
    app.add_url_rule("/transform/workspace-write", "workspace_write_transform", workspace_write_transform, methods=["POST"])


def _transform_inputs():
    body = request.get_json(force=True) or {}
    if not isinstance(body, dict) or not isinstance(body.get("inputs", {}), dict):
        raise ValueError("inputs must be an object")
    return body.get("inputs", {})


def _clean_workspace_line(line):
    return re.sub(r"^\s*\d+\s*\|\s*", "", line)


def _canonical_key(candidate):
    if not isinstance(candidate, str):
        raise ValueError("candidates and memory items must be text")
    cleaned = [_clean_workspace_line(line) for line in candidate.splitlines()]
    for field in ("key", "content"):
        prefix = field + ":"
        for line in cleaned:
            stripped = line.strip()
            if stripped.casefold().startswith(prefix):
                value = " ".join(stripped[len(prefix):].strip().casefold().split())
                if value:
                    return value
    cleaned = [line for line in cleaned if not line.strip().casefold().startswith("file ")]
    return " ".join("\n".join(cleaned).strip().casefold().split())


def _recent_keys(memory):
    if not isinstance(memory, str):
        raise ValueError("recent memory must be text")
    keys = []
    in_keys = False
    for line in memory.splitlines():
        stripped = _clean_workspace_line(line).strip()
        if not in_keys:
            if stripped.casefold() == "recent keys:":
                in_keys = True
            continue
        if not stripped:
            continue
        if not stripped.startswith("- "):
            break
        key = " ".join(stripped[2:].strip().casefold().split())
        if key:
            keys.append(key)
    return keys


def first_novel_transform():
    try:
        inputs = _transform_inputs()
        recent = set(_recent_keys(inputs.get("recent", "")))
        for name in ("candidate_a", "candidate_b", "candidate_c"):
            candidate = inputs.get(name, "")
            if not isinstance(candidate, str):
                raise ValueError(f"{name} must be text")
            if not candidate.strip():
                continue
            key = _canonical_key(candidate)
            if key not in recent:
                return jsonify(outputs={"value": candidate, "key": key, "novel": True})
        fallback = """TYPE: NO MOVE
KEY: refractory-exhausted
CONTENT: All generated move keys are still refractory.
BASIS: Deterministic novelty gate rejected every candidate.
UNCERTAINTY: A later beat or different context may reopen the space."""
        return jsonify(outputs={"value": fallback, "key": "refractory-exhausted", "novel": False})
    except ValueError as exc:
        return jsonify(error=str(exc)), 400


def rolling_memory_transform():
    try:
        inputs = _transform_inputs()
        memory = inputs.get("memory", "")
        item = inputs.get("item", "")
        limit_value = inputs.get("limit", "")
        if not isinstance(item, str):
            raise ValueError("item must be text")
        try:
            limit = int(limit_value) if str(limit_value).strip() else 4
        except (TypeError, ValueError):
            raise ValueError("limit must be an integer from 1 to 50") from None
        if limit < 1 or limit > 50:
            raise ValueError("limit must be an integer from 1 to 50")
        keys = _recent_keys(memory)
        key = _canonical_key(item)
        if key and key != "refractory-exhausted":
            keys = [existing for existing in keys if existing != key]
            keys.append(key)
        keys = keys[-limit:]
        text = "RECENT KEYS:" + ("\n" + "\n".join(f"- {key}" for key in keys) if keys else "")
        return jsonify(outputs={"text": text})
    except ValueError as exc:
        return jsonify(error=str(exc)), 400


def workspace_sample_transform():
    try:
        inputs = _transform_inputs()
        paths = inputs.get("paths", "")
        seed = inputs.get("seed", "")
        lines_value = inputs.get("lines", "")
        if not isinstance(paths, str) or not isinstance(seed, str):
            raise ValueError("paths and seed must be text")
        try:
            line_count = int(lines_value) if str(lines_value).strip() else 8
        except (TypeError, ValueError):
            raise ValueError("lines must be an integer from 1 to 40") from None
        if line_count < 1 or line_count > 40:
            raise ValueError("lines must be an integer from 1 to 40")

        root = workspace_module.WORKSPACE_ROOT.resolve()
        candidates = {}
        for supplied in paths.split(";"):
            supplied = supplied.strip()
            if not supplied:
                continue
            for listed in list_workspace(supplied, root=root).splitlines():
                if not listed or listed.endswith("/"):
                    continue
                path = workspace_module.resolve_workspace_path(listed, root=root)
                try:
                    text = workspace_module.read_text_file(path)
                except (WorkspaceError, OSError):
                    continue
                if text.strip():
                    candidates[path.relative_to(root).as_posix()] = text
        if not candidates:
            return jsonify(outputs={"text": "NONE"})

        ordered = sorted(candidates.items())
        digest = hashlib.sha256(seed.encode("utf-8")).digest()
        file_index = int.from_bytes(digest[:16], "big") % len(ordered)
        relative, text = ordered[file_index]
        source_lines = text.splitlines()
        excerpt_length = min(line_count, len(source_lines))
        start_max = len(source_lines) - excerpt_length
        start = int.from_bytes(digest[16:], "big") % (start_max + 1)
        end = start + excerpt_length
        rendered = f"WEATHER SOURCE: {relative}\nLINES: {start + 1}-{end}\n" + "\n".join(source_lines[start:end])
        return jsonify(outputs={"text": rendered})
    except (ValueError, WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def has_tag_transform():
    try:
        inputs = _transform_inputs()
        text = inputs.get("text", "")
        tag = inputs.get("tag", "")
        if not isinstance(text, str) or not isinstance(tag, str):
            raise ValueError("text and tag must be text")

        wanted = tag.strip().casefold()
        found = False
        in_threads = False
        for line in text.splitlines():
            normalized = _clean_workspace_line(line)
            stripped = normalized.strip()
            if not in_threads:
                if stripped.casefold() == "threads:":
                    in_threads = True
                continue
            if not stripped:
                continue
            if stripped.startswith("- "):
                if stripped[2:].strip().casefold() == wanted:
                    found = True
                continue
            break
        return jsonify(outputs={"bool": found})
    except ValueError as exc:
        return jsonify(error=str(exc)), 400


def gate_transform():
    try:
        inputs = _transform_inputs()
        condition = inputs.get("condition")
        if isinstance(condition, bool):
            enabled = condition
        elif isinstance(condition, str) and condition.casefold() in {"true", "false"}:
            enabled = condition.casefold() == "true"
        else:
            raise ValueError('condition must be boolean true/false or the exact text "true"/"false"')
        if not enabled:
            return jsonify(skipped=True)
        return jsonify(outputs={"value": inputs.get("value", "")})
    except ValueError as exc:
        return jsonify(error=str(exc)), 400


def _workspace_inputs():
    body = request.get_json(force=True) or {}
    if not isinstance(body, dict):
        raise WorkspaceError("request body must be an object")
    inputs = body.get("inputs", {})
    if not isinstance(inputs, dict):
        raise WorkspaceError("inputs must be an object")
    return inputs


def workspace_list_transform():
    try:
        inputs = _workspace_inputs()
        return jsonify(outputs={"text": list_workspace(inputs.get("path", ""))})
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def workspace_read_transform():
    try:
        inputs = _workspace_inputs()
        return jsonify(outputs={"text": read_workspace(inputs.get("path", ""), inputs.get("start", ""), inputs.get("end", ""))})
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def workspace_find_transform():
    try:
        inputs = _workspace_inputs()
        return jsonify(outputs={"text": find_workspace(inputs.get("query", ""), inputs.get("path", "**/*"))})
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def workspace_write_transform():
    try:
        inputs = _workspace_inputs()
        return jsonify(outputs={"text": write_workspace(inputs.get("path", ""), inputs.get("mode", ""), inputs.get("content", ""))})
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def render_template(value, inputs):
    return JINJA.from_string(value or "").render(**inputs)


class OpenRouterConfigurationError(RuntimeError):
    pass


class OpenRouterUpstreamError(RuntimeError):
    pass


def call_openrouter(model, messages):
    api_key = KEY_FILE.read_text(encoding="utf-8").strip() if KEY_FILE.exists() else ""

    if not api_key:
        raise OpenRouterConfigurationError("Add your OpenRouter API key to the configured FlowText data directory (openrouter.key).")

    try:
        response = requests.post(
            "https://openrouter.ai/api/v1/chat/completions",
            headers={
                "Authorization": f"Bearer {api_key}",
                "Content-Type": "application/json",
            },
            json={
                "model": model,
                "messages": messages,
            },
            timeout=120,
        )
        response.raise_for_status()
    except requests.exceptions.ConnectionError as exc:
        detail = str(exc)
        if "WinError 10013" in detail:
            raise OpenRouterUpstreamError(
                "Windows blocked FlowText's outbound HTTPS connection to openrouter.ai (WinError 10013). "
                "Allow the Python executable running FlowText through Windows Firewall or security software, "
                "and permit outbound TCP port 443."
            ) from exc
        raise OpenRouterUpstreamError(f"Could not connect to OpenRouter: {detail}") from exc
    except requests.exceptions.Timeout as exc:
        raise OpenRouterUpstreamError("OpenRouter did not respond within 120 seconds.") from exc
    except requests.exceptions.HTTPError as exc:
        status = exc.response.status_code if exc.response is not None else "unknown"
        raise OpenRouterUpstreamError(f"OpenRouter returned HTTP {status}.") from exc
    except requests.exceptions.RequestException as exc:
        raise OpenRouterUpstreamError(f"OpenRouter request failed: {exc}") from exc

    data = response.json()

    if "choices" not in data:
        raise RuntimeError(
            f"OpenRouter returned an error:\n{data}"
        )
    
    return data["choices"][0]["message"]["content"]


def llm_transform():
    body = request.get_json(force=True) or {}
    inputs = body.get("inputs", {})

    model = inputs.get("model", "").strip()
    prompt = inputs.get("prompt", "")
    system = inputs.get("system", "")

    if not model:
        return jsonify(error="model is required"), 400

    if not prompt:
        return jsonify(error="prompt is required"), 400

    try:
        rendered_prompt = render_template(prompt, inputs)
        rendered_system = render_template(system, inputs)

        messages = []
        if rendered_system.strip():
            messages.append(
                {
                    "role": "system",
                    "content": rendered_system,
                }
            )

        messages.append(
            {
                "role": "user",
                "content": rendered_prompt,
            }
        )

        text = call_openrouter(model, messages)

    except OpenRouterConfigurationError as exc:
        return jsonify(error=str(exc)), 400
    except OpenRouterUpstreamError as exc:
        return jsonify(error=str(exc)), 502
    except Exception as exc:
        return jsonify(error=str(exc)), 500

    return jsonify(outputs={"text": text})


def llm_novel_transform():
    body = request.get_json(force=True) or {}
    inputs = body.get("inputs", {})

    model = inputs.get("model", "").strip()
    prompt = inputs.get("prompt", "")
    system = inputs.get("system", "")
    forbidden_template = inputs.get("forbidden", "")

    if not model:
        return jsonify(error="model is required"), 400

    if not prompt:
        return jsonify(error="prompt is required"), 400

    try:
        rendered_prompt = render_template(prompt, inputs)
        rendered_system = render_template(system, inputs)

        # `forbidden` is deliberately rendered through the same Jinja
        # environment as prompt/system. This lets the graph explicitly
        # construct its query history from other text inputs:
        #
        #     {{seed}}
        #     {{query_a}}
        #     {{query_b}}
        #
        rendered_forbidden = render_template(forbidden_template, inputs)

        forbidden_values = []
        forbidden_set = set()

        for line in rendered_forbidden.splitlines():
            value = line.strip()
            if value and value not in forbidden_set:
                forbidden_values.append(value)
                forbidden_set.add(value)

        last_text = ""

        for attempt in range(4):
            attempt_prompt = rendered_prompt

            if attempt > 0:
                exclusions = "\n".join(forbidden_values)

                attempt_prompt += f"""

Your previous answer was rejected because it exactly duplicated a value that has already been used.

DO NOT SAY ANY OF THESE EXACT STRINGS:
{exclusions}

Choose a different answer.
Output only the answer and nothing else."""

            messages = []

            if rendered_system.strip():
                messages.append(
                    {
                        "role": "system",
                        "content": rendered_system,
                    }
                )

            messages.append(
                {
                    "role": "user",
                    "content": attempt_prompt,
                }
            )

            last_text = call_openrouter(model, messages)
            candidate = last_text.strip()

            if candidate not in forbidden_set:
                return jsonify(outputs={"text": last_text})

            # A rejected candidate becomes forbidden for subsequent
            # attempts as well. This prevents bouncing between duplicates
            # generated during the retry process.
            if candidate and candidate not in forbidden_set:
                forbidden_values.append(candidate)
                forbidden_set.add(candidate)

        # Bounded failure behavior: after four attempts, return whatever
        # Dolphin produced rather than failing the entire Flowtext run.
        return jsonify(outputs={"text": last_text})

    except OpenRouterConfigurationError as exc:
        return jsonify(error=str(exc)), 400
    except OpenRouterUpstreamError as exc:
        return jsonify(error=str(exc)), 502
    except Exception as exc:
        return jsonify(error=str(exc)), 500


def filesearch_transform():
    body = request.get_json(force=True) or {}
    inputs = body.get("inputs", {})

    query_value = inputs.get("query", "")
    if not isinstance(query_value, str):
        return jsonify(error="query must be text"), 400
    query = query_value.strip()
    root_text = inputs.get("root", "").strip()
    limit_text = inputs.get("limit", "").strip()

    if not query:
        return jsonify(error="query is required"), 400

    root = Path(root_text) if root_text else DEFAULT_VAULT

    try:
        limit = int(limit_text) if limit_text else 6
    except ValueError:
        return jsonify(error="limit must be an integer"), 400

    limit = max(1, min(limit, 20))

    if not root.is_dir():
        return jsonify(error=f"root is not a directory: {root}"), 400

    try:
        results = search_markdown(root, query, limit)
    except Exception as exc:
        return jsonify(error=str(exc)), 500

    lines = [
        f"QUERY: {query}",
        f"ROOT: {root}",
        "",
    ]

    if not results:
        lines.append("No matching Markdown files found.")
    else:
        for index, result in enumerate(results, start=1):
            lines.extend(
                [
                    f"--- RESULT {index} ---",
                    f"FILE: {result['path']}",
                    result["snippet"],
                    "",
                ]
            )

    return jsonify(outputs={"text": "\n".join(lines).rstrip()})


def archive_search_transform():
    body = request.get_json(force=True) or {}
    inputs = body.get("inputs", {})

    query = inputs.get("query", "")
    root_text = inputs.get("root", "")
    limit_text = inputs.get("limit", "")

    if not isinstance(query, str):
        return jsonify(error="query must be text"), 400
    if not isinstance(root_text, str):
        return jsonify(error="root must be text"), 400
    if not isinstance(limit_text, str):
        return jsonify(error="limit must be text"), 400

    query = query.strip()
    root_text = root_text.strip()
    limit_text = limit_text.strip()

    if not query:
        return jsonify(error="query is required"), 400

    if len(query) > MAX_QUERY_LENGTH:
        return jsonify(
            error=f"query must be at most {MAX_QUERY_LENGTH} characters"
        ), 400

    terms = query_terms(query)

    if len(terms) > MAX_TERMS:
        return jsonify(
            error=f"query must contain at most {MAX_TERMS} distinct terms"
        ), 400

    if not terms:
        return jsonify(error="query must contain a searchable word"), 400

    try:
        limit = int(limit_text) if limit_text else 4
    except ValueError:
        return jsonify(error="limit must be an integer"), 400

    if limit < 1:
        return jsonify(error="limit must be positive"), 400

    limit = min(limit, MAX_LIMIT)

    root = Path(root_text) if root_text else DEFAULT_ARCHIVE

    try:
        text = search_archive(root, query, limit)
    except ArchiveError as exc:
        return jsonify(error=str(exc)), 400
    except Exception as exc:
        return jsonify(error=str(exc)), 500

    return jsonify(outputs={"text": text})


def search_markdown(root, query, limit):
    query_lower = query.lower()
    raw_terms = re.findall(r"[a-z0-9_'-]+", query_lower)

    terms = []
    seen = set()

    for term in raw_terms:
        if term in SEARCH_STOPWORDS:
            continue
        if term in seen:
            continue

        seen.add(term)
        terms.append(term)

    if not terms:
        terms = raw_terms

    results = []

    for path in root.rglob("*.md"):
        try:
            relative = path.relative_to(root)
        except ValueError:
            relative = path

        if any(part.startswith(".") for part in relative.parts):
            continue

        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue

        text_lower = text.lower()
        path_lower = str(relative).lower()

        score = 0

        for term in terms:
            count = text_lower.count(term)
            score += min(count, 20)

            if term in path_lower:
                score += 8

        if query_lower in text_lower:
            score += 30

        if query_lower in path_lower:
            score += 50

        if score <= 0:
            continue

        results.append(
            {
                "score": score,
                "path": str(relative),
                "snippet": best_snippet(text, terms),
            }
        )

    results.sort(
        key=lambda item: (
            -item["score"],
            item["path"].lower(),
        )
    )

    return results[:limit]


def best_snippet(text, terms):
    if len(text) <= 4000:
        return text.strip()

    lines = text.splitlines()

    if not lines:
        return ""

    best_index = 0
    best_score = -1

    for index, line in enumerate(lines):
        line_lower = line.lower()
        score = sum(line_lower.count(term) for term in terms)

        if score > best_score:
            best_score = score
            best_index = index

    start = max(0, best_index - 3)
    end = min(len(lines), best_index + 4)

    snippet = "\n".join(lines[start:end]).strip()

    if len(snippet) > 2000:
        snippet = snippet[:2000].rstrip() + "\n..."

    return snippet
