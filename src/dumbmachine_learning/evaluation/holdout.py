from __future__ import annotations

import random

from ..db.database import Database


def create_holdout(db: Database, fraction: float = 0.2, seed: int = 0) -> int:
    """Move a deterministic sample out of training, preventing leakage."""
    if not 0.0 <= fraction <= 1.0:
        raise ValueError("fraction must be between zero and one")
    # Provenance labels are structural facts used to construct the graph, not
    # paid/test labels to remove for evaluation.
    rows = db.connection.execute(
        "SELECT * FROM observations WHERE oracle<>'provenance' ORDER BY query_id, word_id"
    ).fetchall()
    selected = [row for row in rows if random.Random(f"{seed}:{row['query_id']}:{row['word_id']}").random() < fraction]
    with db.transaction():
        for row in selected:
            db.connection.execute(
                "INSERT OR IGNORE INTO holdouts(query_id,word_id,judgment,oracle,oracle_version,created_at) VALUES (?,?,?,?,?,?)",
                (row["query_id"], row["word_id"], row["judgment"], row["oracle"], row["oracle_version"], row["created_at"]),
            )
            db.connection.execute("DELETE FROM observations WHERE query_id=? AND word_id=?", (row["query_id"], row["word_id"]))
    return len(selected)

