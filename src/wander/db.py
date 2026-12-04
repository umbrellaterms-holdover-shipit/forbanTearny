from __future__ import annotations

import sqlite3
from pathlib import Path
from forbantearny.config import resource_path

from flask import current_app, g


def get_db() -> sqlite3.Connection:
    if "db" not in g:
        path = Path(current_app.config["DATABASE"])
        path.parent.mkdir(parents=True, exist_ok=True)
        g.db = sqlite3.connect(path, timeout=30)
        g.db.row_factory = sqlite3.Row
        g.db.execute("PRAGMA foreign_keys = ON")
        g.db.execute("PRAGMA journal_mode = WAL")
    return g.db


def close_db(_error=None) -> None:
    connection = g.pop("db", None)
    if connection is not None:
        connection.close()


def init_db() -> None:
    schema = (resource_path("assets") / "schemas/wander.sql").read_text(encoding="utf-8")
    get_db().executescript(schema)


def init_app(app) -> None:
    app.teardown_appcontext(close_db)


def create_page(*, parent_id: int | None, slug: str, title: str, teaser: str, body: str, topic: str) -> int:
    cursor = get_db().execute(
        "INSERT INTO pages (parent_id, slug, title, teaser, body, topic) VALUES (?, ?, ?, ?, ?, ?)",
        (parent_id, slug, title, teaser, body, topic),
    )
    return int(cursor.lastrowid)


def get_page(page_id: int):
    return get_db().execute("SELECT * FROM pages WHERE id = ?", (page_id,)).fetchone()


def get_children(page_id: int):
    return get_db().execute("SELECT * FROM pages WHERE parent_id = ? ORDER BY id", (page_id,)).fetchall()


def record_visit(page_id: int, referrer_page_id: int | None) -> None:
    if referrer_page_id is not None:
        known_referrer = get_db().execute(
            "SELECT 1 FROM pages WHERE id = ?", (referrer_page_id,)
        ).fetchone()
        if known_referrer is None:
            referrer_page_id = None
    with get_db():
        get_db().execute("INSERT INTO visits (page_id, referrer_page_id) VALUES (?, ?)", (page_id, referrer_page_id))


def claim_child_generation(page_id: int) -> bool:
    connection = get_db()
    with connection:
        cursor = connection.execute(
            "UPDATE pages SET generation_status = 'generating' "
            "WHERE id = ? AND generation_status IN ('ready', 'failed') "
            "AND NOT EXISTS (SELECT 1 FROM pages WHERE parent_id = ?)",
            (page_id, page_id),
        )
    return cursor.rowcount == 1


def set_generation_status(page_id: int, status: str) -> None:
    with get_db():
        get_db().execute("UPDATE pages SET generation_status = ? WHERE id = ?", (status, page_id))
