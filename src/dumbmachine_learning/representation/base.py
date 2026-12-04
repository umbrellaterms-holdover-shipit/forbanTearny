from __future__ import annotations

from typing import Protocol

from ..db.database import Database


class RepresentationLearner(Protocol):
    """Boundary for future graph, factorization, or concept learners."""

    name: str

    def fit(self, db: Database) -> None: ...

