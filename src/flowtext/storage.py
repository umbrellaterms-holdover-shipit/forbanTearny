from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from flowtext.config import DATA_DIR, PROJECT_ROOT

ROOT = PROJECT_ROOT
DATA = DATA_DIR
GRAPH_FILE = DATA / "graph.json"
DAGS_DIR = DATA / "dags"
REGISTRY_FILE = DATA / "registry.json"
KEY_FILE = DATA / "openrouter.key"


def read_json(path: Path, fallback: Any) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (FileNotFoundError, json.JSONDecodeError):
        return fallback


def write_json(path: Path, value: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_suffix(path.suffix + ".tmp")
    temp.write_text(json.dumps(value, indent=2, ensure_ascii=False), encoding="utf-8")
    temp.replace(path)


def registry_entry(endpoint: str) -> dict[str, Any] | None:
    return next((item for item in read_json(REGISTRY_FILE, []) if item["endpoint"] == endpoint), None)


def dag_file(dag_id: str) -> Path | None:
    """Return the local file for a safe persistent DAG identifier."""
    if not dag_id or not all(c.isalnum() or c in "-_" for c in dag_id):
        return None
    return DAGS_DIR / f"{dag_id}.json"
