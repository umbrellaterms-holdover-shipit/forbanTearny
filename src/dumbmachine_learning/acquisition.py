from __future__ import annotations

import random
import math
from dataclasses import dataclass
from enum import StrEnum
from typing import Protocol, Sequence

from .db.database import Database
from .learning.game import known_partition_utility, sparse_exploration_value


class AcquisitionMode(StrEnum):
    QUERY_DISCOVERY = "query_discovery"
    WORD_PROBE = "word_probe"


@dataclass(frozen=True)
class AcquisitionAction:
    query_id: int
    word_id: int
    acquisition_mode: AcquisitionMode
    expected_utility: float
    reason: str


def word_partition_utility(db: Database, word_id: int, query_ids: Sequence[int]) -> float:
    valid, invalid, uncertain, unknown = _word_partition_counts(db, word_id, query_ids)
    return known_partition_utility(valid, invalid, uncertain, unknown)


def word_exploration_value(db: Database, word_id: int, query_ids: Sequence[int]) -> float:
    valid, invalid, uncertain, unknown = _word_partition_counts(db, word_id, query_ids)
    return sparse_exploration_value(valid, invalid, uncertain, unknown)


def _word_partition_counts(db: Database, word_id: int, query_ids: Sequence[int]) -> tuple[int, int, int, int]:
    if not query_ids:
        return 0, 0, 0, 0
    placeholders = ",".join("?" for _ in query_ids)
    rows = db.connection.execute(
        f"""SELECT judgment,COUNT(*) count FROM observations
            WHERE word_id=? AND query_id IN ({placeholders}) GROUP BY judgment""",
        (word_id, *query_ids),
    )
    counts = {int(row[0]): int(row[1]) for row in rows}
    observed = sum(counts.values())
    return counts.get(1, 0), counts.get(0, 0), counts.get(2, 0), len(query_ids) - observed


@dataclass(frozen=True)
class ProbeWordProposal:
    word_id: int
    known_partition_utility: float
    exploration_value: float
    coverage: float
    reason: str


class ProbeWordSelector(Protocol):
    name: str
    def select(self, db: Database, query_ids: Sequence[int], count: int, seed: int) -> list[ProbeWordProposal]: ...


class BalancedProbeWordSelector:
    """Retrieve partial signatures in bulk, then reproducibly bootstrap missing probes."""
    name = "balanced-probe-v1"

    def select(self, db: Database, query_ids: Sequence[int], count: int, seed: int) -> list[ProbeWordProposal]:
        if not query_ids or count < 1:
            return []
        placeholders = ",".join("?" for _ in query_ids)
        rows = db.connection.execute(
            f"""SELECT word_id,
                 SUM(judgment=1) valid,SUM(judgment=0) invalid,SUM(judgment=2) uncertain,COUNT(*) observed
                 FROM observations WHERE query_id IN ({placeholders})
                 GROUP BY word_id HAVING COUNT(*)>=2 AND COUNT(*)<?""", (*query_ids, len(query_ids)),
        ).fetchall()
        rng = random.Random(seed)
        ranked: list[tuple[float, float, float, float, int]] = []
        for row in rows:
            valid, invalid, uncertain, observed = (int(row[key] or 0) for key in ("valid", "invalid", "uncertain", "observed"))
            unknown = len(query_ids) - observed
            utility = known_partition_utility(valid, invalid, uncertain, unknown)
            exploration = sparse_exploration_value(valid, invalid, uncertain, unknown)
            ranked.append((utility, observed / len(query_ids), exploration, rng.random(), int(row["word_id"])))
        ranked.sort(reverse=True)
        proposals = [ProbeWordProposal(item[4], item[0], item[2], item[1],
                     "high observed discrimination within this query population") for item in ranked[:count]]
        selected = {item.word_id for item in proposals}
        total_words = int(db.connection.execute("SELECT COUNT(*) FROM words").fetchone()[0])
        attempts = 0
        while len(proposals) < count and len(selected) < total_words:
            attempts += 1
            if attempts > max(1000, total_words * 5):
                raise LookupError("not enough probe words with unknown membership in the query population")
            offset = rng.randrange(total_words)
            row = db.connection.execute("SELECT id FROM words ORDER BY id LIMIT 1 OFFSET ?", (offset,)).fetchone()
            assert row is not None
            word_id = int(row[0])
            if word_id in selected:
                continue
            observed = int(db.connection.execute(
                f"SELECT COUNT(*) FROM observations WHERE word_id=? AND query_id IN ({placeholders})",
                (word_id, *query_ids),
            ).fetchone()[0])
            if observed >= len(query_ids):
                continue
            selected.add(word_id)
            utility = word_partition_utility(db, word_id, query_ids)
            exploration = word_exploration_value(db, word_id, query_ids)
            proposals.append(ProbeWordProposal(word_id, utility, exploration, observed / len(query_ids),
                             "reproducible bootstrap sample with insufficient shared evidence"))
        return proposals


@dataclass(frozen=True)
class SelectedEndpoint:
    id: int
    role: str
    binary_degree: int
    valid_count: int
    invalid_count: int
    entropy: float
    score: float | None
    reason: str


class ObservedAnchorSelector:
    """Select supported, discriminating, behaviorally diverse canonical anchors."""
    name = "observed-entropy-diversity-v1"

    def select_words(self, db: Database, count: int, minimum_support: int, seed: int) -> list[SelectedEndpoint]:
        return self._select(db, "word", count, minimum_support, seed)

    def select_queries(self, db: Database, count: int, minimum_support: int, seed: int) -> list[SelectedEndpoint]:
        return self._select(db, "query", count, minimum_support, seed)

    def _select(self, db: Database, axis: str, count: int, minimum_support: int,
                seed: int) -> list[SelectedEndpoint]:
        if count <= 0:
            return []
        entity, opposite = ("word_id", "query_id") if axis == "word" else ("query_id", "word_id")
        rows = db.connection.execute(
            f"""SELECT {entity} id,SUM(judgment=1) valid,SUM(judgment=0) invalid,COUNT(*) degree
                 FROM observations WHERE judgment IN (0,1) GROUP BY {entity}
                 HAVING COUNT(*)>=?""", (minimum_support,)).fetchall()
        rng = random.Random(f"{seed}:{axis}")
        candidates = []
        for row in rows:
            valid, invalid, degree = int(row["valid"] or 0), int(row["invalid"] or 0), int(row["degree"])
            probability = valid / degree
            entropy = 0.0 if probability in (0.0, 1.0) else (
                -probability * math.log2(probability) - (1 - probability) * math.log2(1 - probability))
            score = entropy * math.log1p(degree)
            candidates.append({"id": int(row["id"]), "valid": valid, "invalid": invalid,
                               "degree": degree, "entropy": entropy, "score": score,
                               "jitter": rng.random()})
        candidates.sort(key=lambda item: (-item["score"], item["jitter"], item["id"]))
        pool = candidates[:max(count * 20, count)]
        if not pool:
            return []
        placeholders = ",".join("?" for _ in pool)
        signatures: dict[int, dict[int, int]] = {item["id"]: {} for item in pool}
        for row in db.connection.execute(
            f"""SELECT {entity} id,{opposite} opposite,judgment FROM observations
                 WHERE judgment IN (0,1) AND {entity} IN ({placeholders})""",
            tuple(item["id"] for item in pool)):
            signatures[int(row["id"])][int(row["opposite"])] = int(row["judgment"])
        selected = []
        remaining = pool.copy()
        while remaining and len(selected) < count:
            def adjusted(candidate):
                maximum_similarity = max((self._agreement(signatures[candidate["id"]], signatures[item["id"]])
                                          for item in selected), default=0.0)
                return candidate["score"] * (1.0 - 0.5 * maximum_similarity)
            choice = max(remaining, key=lambda item: (adjusted(item), item["score"], -item["id"]))
            selected.append(choice)
            remaining.remove(choice)
        return [SelectedEndpoint(item["id"], "anchor", item["degree"], item["valid"], item["invalid"],
                                 item["entropy"], item["score"],
                                 "supported high-entropy canonical anchor with diversity penalty")
                for item in selected]

    @staticmethod
    def _agreement(left: dict[int, int], right: dict[int, int]) -> float:
        shared = set(left) & set(right)
        return sum(left[key] == right[key] for key in shared) / len(shared) if shared else 0.0


def exploratory_queries(db: Database, count: int, seed: int, exclude: set[int]) -> list[int]:
    """Bounded reproducible query sampling disjoint from anchors."""
    if count <= 0:
        return []
    maximum = int(db.connection.execute("SELECT COALESCE(MAX(id),0) FROM queries").fetchone()[0])
    rng = random.Random(f"{seed}:exploratory-queries")
    selected, sentences = [], set()
    attempts = 0
    while len(selected) < count:
        attempts += 1
        if attempts > max(1000, count * 200):
            raise LookupError("not enough exploratory queries")
        pivot = rng.randint(1, maximum)
        row = db.connection.execute(
            "SELECT id,sentence_id FROM queries WHERE id>=? ORDER BY id LIMIT 1", (pivot,)).fetchone()
        if row is None:
            continue
        query_id, sentence_id = int(row[0]), int(row[1])
        if query_id in exclude or query_id in selected or sentence_id in sentences:
            continue
        selected.append(query_id)
        sentences.add(sentence_id)
    return selected
