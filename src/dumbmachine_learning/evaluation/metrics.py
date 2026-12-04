from __future__ import annotations

from collections import Counter
from typing import Callable

from ..db.database import Database
from ..models import Judgment


def _majority(rows: list[object], fallback: Judgment = Judgment.INVALID) -> Judgment:
    counts = Counter(Judgment(int(row[0])) for row in rows if Judgment(int(row[0])) is not Judgment.UNCERTAIN)
    return max(counts, key=lambda item: (counts[item], item is Judgment.INVALID)) if counts else fallback


def evaluate_baselines(db: Database) -> dict[str, dict[str, float | int]]:
    holdouts = db.connection.execute("SELECT * FROM holdouts ORDER BY id").fetchall()
    outcomes: dict[str, list[bool]] = {"always_invalid": [], "per_query": [], "per_word": []}
    for item in holdouts:
        truth = Judgment(item["judgment"])
        if truth is Judgment.UNCERTAIN:
            continue
        query_rows = db.connection.execute("SELECT judgment FROM observations WHERE query_id=?", (item["query_id"],)).fetchall()
        word_rows = db.connection.execute("SELECT judgment FROM observations WHERE word_id=?", (item["word_id"],)).fetchall()
        predictions = {
            "always_invalid": Judgment.INVALID,
            "per_query": _majority(list(query_rows)),
            "per_word": _majority(list(word_rows)),
        }
        for name, prediction in predictions.items():
            outcomes[name].append(prediction is truth)
    return {
        name: {"correct": sum(values), "total": len(values), "accuracy": sum(values) / len(values) if values else 0.0}
        for name, values in outcomes.items()
    }

