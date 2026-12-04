from __future__ import annotations

import json
import random
from typing import Sequence

from ..db.database import Database
from ..models import ExperimentReason, Judgment, LearningEvent
from ..oracle.base import GrammarOracle
from ..queries.generation import substitute
from ..queries.selector import InformationGainPolicy, QuerySelectionPolicy
from .candidate_set import CandidatePopulation
from .membership import BayesianMembershipEstimator, MembershipEstimator


class LearningSession:
    """Inspectable, one-experiment-at-a-time acquisition orchestrator."""

    def __init__(
        self, db: Database, session_id: int, oracle: GrammarOracle,
        policy: QuerySelectionPolicy | None = None, estimator: MembershipEstimator | None = None,
    ) -> None:
        self.db = db
        self.row = db.session(session_id)
        self.id = session_id
        self.oracle = oracle
        self.policy = policy or InformationGainPolicy()
        self.estimator = estimator or BayesianMembershipEstimator(db)
        self.population = CandidatePopulation(db, int(self.row["population_id"]))
        self.random = random.Random(int(self.row["seed"]) + int(self.row["step_count"]))

    @classmethod
    def create(
        cls, db: Database, name: str, oracle: GrammarOracle, population_id: int,
        seed: int = 0, policy: QuerySelectionPolicy | None = None,
        estimator: MembershipEstimator | None = None, config: dict[str, object] | None = None,
    ) -> LearningSession:
        policy = policy or InformationGainPolicy()
        estimator = estimator or BayesianMembershipEstimator(db)
        session_id = db.create_session(name, population_id, policy.name, estimator.name, oracle.name, seed, config or {})
        return cls(db, session_id, oracle, policy, estimator)

    def step(self, query_ids: Sequence[int] | None = None) -> LearningEvent:
        if query_ids is None:
            query_ids = [int(r[0]) for r in self.db.connection.execute("SELECT id FROM queries ORDER BY id")]
        score = self.policy.select(query_ids, self.population, self.estimator)
        unknown = list(self.population.partition(score.query_id).unknown)
        if not unknown:
            raise LookupError("selected query has no unobserved candidates")
        word_id = self.random.choice(unknown)
        word = str(self.db.connection.execute("SELECT text FROM words WHERE id=?", (word_id,)).fetchone()[0])
        sentence = substitute(self.db, score.query_id, word)
        cached_judgment = self.db.observation(score.query_id, word_id)
        cached = cached_judgment is not None
        judgment = cached_judgment if cached_judgment is not None else self.oracle.judge(sentence)
        if not cached:
            self.db.store_observation(score.query_id, word_id, judgment, self.oracle.name, self.oracle.version)
        step = int(self.db.session(self.id)["step_count"]) + 1
        reason = ExperimentReason.QUERY_SELECTION
        self.db.record_experiment({
            "session_id": self.id, "step": step, "query_id": score.query_id, "word_id": word_id,
            "population_id": self.population.id, "reason": reason.value, "policy": self.policy.name,
            "utility": score.utility, "input_sentence": sentence, "judgment": int(judgment),
            "cached": int(cached), "metadata_json": json.dumps({"partition": {
                "valid": score.valid, "invalid": score.invalid, "uncertain": score.uncertain, "unknown": score.unknown
            }}, sort_keys=True),
        })
        self.row = self.db.session(self.id)
        return LearningEvent(self.id, step, score.query_id, word_id, sentence, judgment, cached, score.utility, reason)

