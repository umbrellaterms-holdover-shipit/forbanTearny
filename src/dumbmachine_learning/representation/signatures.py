from __future__ import annotations

from ..db.database import Database
from ..models import Judgment


def behavioral_signature(db: Database, word_id: int) -> dict[int, Judgment]:
    return {int(row["query_id"]): Judgment(row["judgment"]) for row in db.connection.execute(
        "SELECT query_id, judgment FROM observations WHERE word_id=? ORDER BY query_id", (word_id,)
    )}

