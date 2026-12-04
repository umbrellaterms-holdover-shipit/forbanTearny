from __future__ import annotations

import math
from typing import Sequence

import numpy as np
from tqdm import tqdm

from ..db.database import Database
from ..evaluation.endpoint_learning_curve import (fit_query_endpoint, fit_target,
                                                   predict_query_endpoint, predict_target)
from ..evaluation.latent_holdout import BiasLatentModel, LatentHoldoutExperiment
from .membership import MembershipEstimate, MembershipSource


class LatentMembershipModel:
    """Reusable canonical latent space behind the production membership boundary."""
    name = "canonical-latent-v1"

    def __init__(self, db: Database, rank: int = 3, regularization: float = .1,
                 min_word_observations: int = 50, min_query_observations: int = 5,
                 max_iterations: int = 300,
                 excluded_word_ids: Sequence[int] = (),
                 excluded_query_ids: Sequence[int] = (), progress: bool = False) -> None:
        self.db, self.rank = db, rank
        self.min_word_observations = min_word_observations
        self.min_query_observations = min_query_observations
        bar = tqdm(total=2, desc="Latent space", unit="stage", disable=not progress,
                   dynamic_ncols=True)
        try:
            bar.set_postfix(stage="loading supported graph", refresh=True)
            dataset = LatentHoldoutExperiment(db)._load_canonical(
                min_word_observations, min_query_observations, include_unpruned_stats=False)
            excluded_words, excluded_queries = set(excluded_word_ids), set(excluded_query_ids)
            self.cells = [cell for cell in dataset["cells"]
                          if cell[0] not in excluded_words and cell[1] not in excluded_queries]
            bar.update(1); bar.set_postfix(stage=f"fitting rank {rank}", refresh=True)
            self.model = BiasLatentModel(rank, regularization=regularization,
                                         epochs=max_iterations, seed=rank * 1009).fit(self.cells)
            bar.update(1)
        finally:
            bar.close()
        self.by_word: dict[int, list[tuple[int, int, int]]] = {}
        self.by_query: dict[int, list[tuple[int, int, int]]] = {}
        for cell in self.cells:
            self.by_word.setdefault(cell[0], []).append(cell)
            self.by_query.setdefault(cell[1], []).append(cell)
        self._adapted: dict[int, tuple[int, float, np.ndarray]] = {}
        self._adapted_queries: dict[int, tuple[int, float, np.ndarray]] = {}

    def estimate(self, word_id: int, query_id: int) -> MembershipEstimate:
        row = self.db.connection.execute(
            "SELECT judgment,oracle FROM observations WHERE word_id=? AND query_id=?",
            (word_id, query_id)).fetchone()
        if row is not None and int(row["judgment"]) in (0, 1):
            source = MembershipSource.PROVENANCE if row["oracle"] == "provenance" else MembershipSource.OBSERVED
            return MembershipEstimate(float(row["judgment"]), 1.0, source)
        support = len(self.by_word.get(word_id, ()))
        if word_id in self.model.wi and query_id in self.model.qi:
            probability = self.model.predict(word_id, query_id)
        elif query_id in self.model.qi:
            observations = [cell for cell in self._word_observations(word_id) if cell[1] in self.model.qi]
            if not observations:
                return MembershipEstimate(None, 0.0, MembershipSource.UNKNOWN)
            cached = self._adapted.get(word_id)
            if cached is None or cached[0] != len(observations):
                bias, vector = fit_target(self.model, observations, self.rank)
                self._adapted[word_id] = (len(observations), bias, vector)
            _, bias, vector = self._adapted[word_id]
            probability = predict_target(self.model, query_id, bias, vector)
            support = len(observations)
        elif word_id in self.model.wi:
            observations = [cell for cell in self._query_observations(query_id) if cell[0] in self.model.wi]
            if not observations:
                return MembershipEstimate(None, 0.0, MembershipSource.UNKNOWN)
            cached = self._adapted_queries.get(query_id)
            if cached is None or cached[0] != len(observations):
                bias, vector = fit_query_endpoint(self.model, observations, self.rank)
                self._adapted_queries[query_id] = (len(observations), bias, vector)
            _, bias, vector = self._adapted_queries[query_id]
            probability = predict_query_endpoint(self.model, word_id, bias, vector)
            support = len(observations)
        else:
            return MembershipEstimate(None, 0.0, MembershipSource.UNKNOWN)
        confidence = min(1.0, math.log1p(support) / math.log(21)) * (0.5 + abs(probability - .5))
        return MembershipEstimate(float(probability), float(confidence), MembershipSource.INFERRED)

    def _word_observations(self, word_id: int) -> list[tuple[int, int, int]]:
        return [(word_id, int(row["query_id"]), int(row["judgment"])) for row in
                self.db.connection.execute(
                    "SELECT query_id,judgment FROM observations WHERE word_id=? AND judgment IN (0,1)",
                    (word_id,))]

    def _query_observations(self, query_id: int) -> list[tuple[int, int, int]]:
        return [(int(row["word_id"]), query_id, int(row["judgment"])) for row in
                self.db.connection.execute(
                    "SELECT word_id,judgment FROM observations WHERE query_id=? AND judgment IN (0,1)",
                    (query_id,))]

    def invalidate_word(self, word_id: int) -> None:
        self._adapted.pop(word_id, None)

    def invalidate_query(self, query_id: int) -> None:
        self._adapted_queries.pop(query_id, None)

    def word_parameters(self, word_id: int) -> tuple[float, np.ndarray, int] | None:
        """Return one word endpoint in background coordinates, adapting at most once per evidence version."""
        if word_id in self.model.wi:
            index = self.model.wi[word_id]
            return (float(self.model.word_bias[index]), self.model.word_factors[index].copy(),
                    len(self.by_word.get(word_id, ())))
        observations = [cell for cell in self._word_observations(word_id) if cell[1] in self.model.qi]
        if not observations:
            return None
        cached = self._adapted.get(word_id)
        if cached is None or cached[0] != len(observations):
            bias, vector = fit_target(self.model, observations, self.rank)
            cached = self._adapted[word_id] = (len(observations), bias, vector)
        return float(cached[1]), cached[2].copy(), len(observations)

    def query_parameters(self, query_id: int) -> tuple[float, np.ndarray, int] | None:
        """Return one query endpoint in background coordinates, adapting at most once per evidence version."""
        if query_id in self.model.qi:
            index = self.model.qi[query_id]
            support = len(self.by_query.get(query_id, ()))
            return (float(self.model.query_bias[index]), self.model.query_factors[index].copy(), support)
        observations = [cell for cell in self._query_observations(query_id) if cell[0] in self.model.wi]
        if not observations:
            return None
        cached = self._adapted_queries.get(query_id)
        if cached is None or cached[0] != len(observations):
            bias, vector = fit_query_endpoint(self.model, observations, self.rank)
            cached = self._adapted_queries[query_id] = (len(observations), bias, vector)
        return float(cached[1]), cached[2].copy(), len(observations)

    def nearest_words(self, word_id: int, limit: int = 20) -> list[tuple[int, float]]:
        if word_id not in self.model.wi:
            return []
        source = self.model.word_factors[self.model.wi[word_id]]
        source_norm = np.linalg.norm(source)
        if source_norm == 0:
            return []
        norms = np.linalg.norm(self.model.word_factors, axis=1)
        scores = self.model.word_factors @ source / np.maximum(1e-12, norms * source_norm)
        order = np.argsort(-scores)
        return [(self.model.words[int(index)], float(scores[index])) for index in order
                if self.model.words[int(index)] != word_id][:limit]

    def compatible_words(self, query_id: int, limit: int = 20,
                         threshold: float = .5) -> list[tuple[int, float]]:
        values = [(word, estimate.probability_valid) for word in self.model.words
                  if (estimate := self.estimate(word, query_id)).probability_valid is not None]
        return sorted((item for item in values if item[1] >= threshold),
                      key=lambda item: (-item[1], item[0]))[:limit]

    def nearest_queries(self, query_id: int, limit: int = 20) -> list[tuple[int, float]]:
        if query_id not in self.model.qi:
            return []
        source = self.model.query_factors[self.model.qi[query_id]]
        norm = np.linalg.norm(source)
        if norm == 0:
            return []
        norms = np.linalg.norm(self.model.query_factors, axis=1)
        scores = self.model.query_factors @ source / np.maximum(1e-12, norms * norm)
        order = np.argsort(-scores)
        return [(self.model.queries[int(index)], float(scores[index])) for index in order
                if self.model.queries[int(index)] != query_id][:limit]
