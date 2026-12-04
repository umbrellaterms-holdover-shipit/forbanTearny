from __future__ import annotations

from dataclasses import dataclass

from ..db.database import Database
from ..models import Judgment


@dataclass(frozen=True)
class CandidatePartition:
    valid: tuple[int, ...]
    invalid: tuple[int, ...]
    uncertain: tuple[int, ...]
    unknown: tuple[int, ...]


@dataclass(frozen=True)
class CandidatePopulation:
    db: Database
    id: int

    @property
    def word_ids(self) -> list[int]:
        return self.db.active_word_ids(self.id)

    def partition(self, query_id: int) -> CandidatePartition:
        rows = self.db.connection.execute(
            """SELECT cpw.word_id, o.judgment
               FROM candidate_population_words cpw
               LEFT JOIN observations o ON o.word_id=cpw.word_id AND o.query_id=?
               WHERE cpw.population_id=? AND cpw.active=1 ORDER BY cpw.word_id""",
            (query_id, self.id),
        )
        groups: dict[Judgment | None, list[int]] = {None: [], **{item: [] for item in Judgment}}
        for row in rows:
            key = None if row["judgment"] is None else Judgment(row["judgment"])
            groups[key].append(int(row["word_id"]))
        return CandidatePartition(
            tuple(groups[Judgment.VALID]), tuple(groups[Judgment.INVALID]),
            tuple(groups[Judgment.UNCERTAIN]), tuple(groups[None]),
        )

