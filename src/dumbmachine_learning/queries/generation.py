from __future__ import annotations

from ..corpus.tokenizer import render_tokens
from ..db.database import Database


def substitute(db: Database, query_id: int, candidate: str) -> str:
    query, tokens = db.query_tokens(query_id)
    pieces = [candidate if row["position"] == query["slot_position"] else row["literal"] for row in tokens]
    return render_tokens(pieces)


def query_text(db: Database, query_id: int) -> str:
    return substitute(db, query_id, "___")

