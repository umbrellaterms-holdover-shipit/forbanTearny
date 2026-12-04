from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum
from typing import Protocol

from ..db.database import Database


class MembershipSource(StrEnum):
    OBSERVED = "observed"
    PROVENANCE = "provenance"
    INFERRED = "inferred"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class MembershipEstimate:
    probability_valid: float | None
    confidence: float
    source: MembershipSource


class MembershipModel(Protocol):
    """Boundary between immutable evidence and replaceable generalization."""
    name: str
    def estimate(self, word_id: int, query_id: int) -> MembershipEstimate: ...


class ObservedMembershipModel:
    """Evidence-only model; it deliberately makes no prediction for UNKNOWN pairs."""
    name = "observed-only-v1"

    def __init__(self, db: Database) -> None:
        self.db = db

    def estimate(self, word_id: int, query_id: int) -> MembershipEstimate:
        row = self.db.connection.execute(
            "SELECT judgment,oracle FROM observations WHERE word_id=? AND query_id=?",
            (word_id, query_id),
        ).fetchone()
        if row is None or int(row["judgment"]) == 2:
            return MembershipEstimate(None, 0.0, MembershipSource.UNKNOWN)
        source = MembershipSource.PROVENANCE if row["oracle"] == "provenance" else MembershipSource.OBSERVED
        return MembershipEstimate(float(int(row["judgment"])), 1.0, source)
