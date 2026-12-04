from __future__ import annotations

import random
from typing import Protocol, Sequence

from ..db.database import Database
from ..learning.candidate_set import CandidatePopulation
from ..learning.information import expected_binary_information
from ..learning.membership import MembershipEstimator
from ..models import QueryScore


class QuerySelectionPolicy(Protocol):
    name: str

    def select(self, query_ids: Sequence[int], population: CandidatePopulation, estimator: MembershipEstimator) -> QueryScore: ...


def score_query(query_id: int, population: CandidatePopulation, estimator: MembershipEstimator) -> QueryScore:
    partition = population.partition(query_id)
    probabilities = [estimator.probability_valid(w, query_id, population.id) for w in partition.unknown]
    valid_mass = len(partition.valid) + sum(probabilities)
    invalid_mass = len(partition.invalid) + sum(1.0 - p for p in probabilities)
    uncertain_mass = len(partition.uncertain)
    utility = expected_binary_information(valid_mass, invalid_mass, uncertain_mass)
    return QueryScore(query_id, utility, len(partition.valid), len(partition.invalid), len(partition.uncertain), len(partition.unknown))


class InformationGainPolicy:
    name = "candidate-local-information-v1"

    def select(self, query_ids: Sequence[int], population: CandidatePopulation, estimator: MembershipEstimator) -> QueryScore:
        if not query_ids:
            raise LookupError("no queries available")
        scores = (score_query(query_id, population, estimator) for query_id in query_ids)
        return max(scores, key=lambda item: (item.utility, item.unknown, -item.query_id))


class RandomQueryPolicy:
    name = "random-v1"

    def __init__(self, seed: int = 0) -> None:
        self.random = random.Random(seed)

    def select(self, query_ids: Sequence[int], population: CandidatePopulation, estimator: MembershipEstimator) -> QueryScore:
        if not query_ids:
            raise LookupError("no queries available")
        return score_query(self.random.choice(list(query_ids)), population, estimator)

