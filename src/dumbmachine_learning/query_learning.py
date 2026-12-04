from __future__ import annotations

import random
from dataclasses import dataclass

import numpy as np
from scipy.special import expit

from .acquisition import ObservedAnchorSelector
from .db.database import Database
from .evaluation.endpoint_learning_curve import fit_query_endpoint
from .models import Judgment
from .oracle.base import GrammarOracle
from .queries.generation import substitute
from .representation.latent import LatentMembershipModel


def standard_probe_words(db: Database, count: int = 128, seed: int = 42) -> list[int]:
    anchors = ObservedAnchorSelector().select_words(db, count, minimum_support=5, seed=seed)
    return [item.id for item in anchors]


def choose_probe_word(strategy: str, space: LatentMembershipModel, candidates: list[int],
                      query_id: int, revealed: list[tuple[int, int, int]],
                      rng: random.Random) -> int:
    ordered = sorted(candidates)
    if strategy == "random":
        return rng.choice(ordered)
    if strategy == "high-information":
        # The reusable panel is already ranked by support, entropy, and diversity.
        return candidates[0]
    rank, model = space.rank, space.model
    bias, vector = ((0.0, np.zeros(rank)) if not revealed else
                    fit_query_endpoint(model, revealed, rank))
    indices = np.asarray([model.wi[word] for word in ordered], dtype=np.intp)
    design = np.column_stack((np.ones(len(indices)), model.word_factors[indices]))
    probabilities = expit(model.mu + model.word_bias[indices] + bias +
                          model.word_factors[indices] @ vector)
    if revealed:
        ri = np.asarray([model.wi[word] for word, _, _ in revealed], dtype=np.intp)
        rd = np.column_stack((np.ones(len(ri)), model.word_factors[ri]))
        rp = expit(model.mu + model.word_bias[ri] + bias + model.word_factors[ri] @ vector)
        hessian = rd.T @ ((rp * (1 - rp))[:, None] * rd)
    else:
        hessian = np.zeros((rank + 1, rank + 1))
    covariance = np.linalg.pinv(hessian + model.regularization * np.eye(rank + 1))
    scores = []
    for position, row in enumerate(design):
        remaining = np.delete(design, position, axis=0)
        influence = remaining @ covariance @ row if len(remaining) else np.zeros(1)
        scores.append(probabilities[position] * (1 - probabilities[position]) *
                      float(influence @ influence) / max(1, len(remaining)))
    return ordered[int(np.argmax(scores))]


@dataclass(frozen=True)
class QueryLearningStep:
    query_id: int
    word_id: int
    word: str
    rendered_sentence: str
    judgment: Judgment
    cached: bool
    support: int
    strategy: str


class QueryEndpointLearner:
    def __init__(self, db: Database, query_id: int, oracle: GrammarOracle,
                 strategy: str = "active-latent", seed: int = 42,
                 probe_count: int = 128, space: LatentMembershipModel | None = None,
                 progress: bool = False) -> None:
        db.query_tokens(query_id)  # validate and preserve canonical query identity
        self.db, self.query_id, self.oracle = db, query_id, oracle
        self.strategy, self.seed = strategy, seed
        self.space = space or LatentMembershipModel(
            db, excluded_query_ids=(query_id,), progress=progress)
        panel = standard_probe_words(db, probe_count, seed)
        self.panel = [word for word in panel if word in self.space.model.wi]
        if not self.panel:
            self.panel = list(self.space.model.words[:probe_count])

    def step(self) -> QueryLearningStep:
        observed = {int(row["word_id"]): int(row["judgment"]) for row in
                    self.db.connection.execute(
                        "SELECT word_id,judgment FROM observations WHERE query_id=?", (self.query_id,))}
        candidates = [word for word in self.panel if word not in observed]
        if not candidates:
            raise LookupError("query has no unobserved probe words")
        revealed = [(word, self.query_id, label) for word, label in observed.items()
                    if label in (0, 1) and word in self.space.model.wi]
        rng = random.Random(f"{self.seed}:{self.query_id}:{len(observed)}:{self.strategy}")
        word_id = choose_probe_word(self.strategy, self.space, candidates,
                                    self.query_id, revealed, rng)
        word = str(self.db.connection.execute("SELECT text FROM words WHERE id=?", (word_id,)).fetchone()[0])
        rendered = substitute(self.db, self.query_id, word)
        cached_judgment = self.db.observation(self.query_id, word_id)
        judgment = cached_judgment if cached_judgment is not None else self.oracle.judge(rendered)
        cached = cached_judgment is not None
        if not cached:
            self.db.store_observation(self.query_id, word_id, judgment,
                                      self.oracle.name, self.oracle.version)
            self.space.invalidate_query(self.query_id)
        support = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM observations WHERE query_id=? AND judgment IN (0,1)",
            (self.query_id,)).fetchone()[0])
        return QueryLearningStep(self.query_id, word_id, word, rendered, judgment,
                                 cached, support, self.strategy)
