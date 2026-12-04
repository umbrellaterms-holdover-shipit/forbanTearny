from __future__ import annotations

from typing import Protocol

from ..db.database import Database


class MembershipEstimator(Protocol):
    name: str

    def probability_valid(self, word_id: int, query_id: int, population_id: int) -> float: ...


class BayesianMembershipEstimator:
    """Beta-smoothed blend of word and candidate-local query frequencies."""

    name = "bayesian-frequency-v1"

    def __init__(self, db: Database, alpha: float = 1.0, beta: float = 1.0) -> None:
        self.db = db
        self.alpha = alpha
        self.beta = beta

    def probability_valid(self, word_id: int, query_id: int, population_id: int) -> float:
        query_row = self.db.connection.execute(
            """SELECT SUM(o.judgment=1) AS yes, SUM(o.judgment=0) AS no
               FROM candidate_population_words cpw
               JOIN observations o ON o.word_id=cpw.word_id
               WHERE cpw.population_id=? AND cpw.active=1 AND o.query_id=? AND o.judgment IN (0,1)""",
            (population_id, query_id),
        ).fetchone()
        word_row = self.db.connection.execute(
            "SELECT SUM(judgment=1) AS yes, SUM(judgment=0) AS no FROM observations WHERE word_id=? AND judgment IN (0,1)",
            (word_id,),
        ).fetchone()
        yes = self.alpha + float(query_row["yes"] or 0) + float(word_row["yes"] or 0)
        no = self.beta + float(query_row["no"] or 0) + float(word_row["no"] or 0)
        return yes / (yes + no)

