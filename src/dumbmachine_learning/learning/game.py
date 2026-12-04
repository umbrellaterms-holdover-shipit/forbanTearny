from __future__ import annotations

import time
import json
import random
from dataclasses import dataclass
from typing import Protocol

from ..db.database import Database
from ..models import Judgment
from ..oracle.base import GrammarOracle
from ..queries.generation import substitute
from .information import expected_binary_information


def known_partition_utility(valid: int, invalid: int, uncertain: int, unknown: int) -> float:
    """Observed split utility discounted by coverage; UNKNOWN contributes no fake labels."""
    known = valid + invalid
    total = known + uncertain + unknown
    if not known or not total:
        return 0.0
    return expected_binary_information(valid, invalid, uncertain) * known / total


def sparse_exploration_value(valid: int, invalid: int, uncertain: int, unknown: int) -> float:
    """Value of buying evidence, kept separate from known partition utility."""
    known = valid + invalid
    total = known + uncertain + unknown
    return (unknown / total if total else 0.0) / (1.0 + known)


@dataclass(frozen=True)
class ExperimentProposal:
    query_id: int
    word_id: int
    expected_utility: float
    exploration_value: float
    reason: str
    retrieval_count: int
    queries_scored: int
    profile: dict[str, float]


@dataclass(frozen=True)
class LearningStepResult:
    game_id: int
    step_number: int
    query_id: int
    candidate_word_id: int
    word: str
    rendered_sentence: str
    judgment: Judgment
    cached: bool
    candidates_before: int
    candidates_after: int
    expected_utility: float
    exploration_value: float
    selection_reason: str
    retrieval_count: int
    queries_scored: int
    selection_ms: float
    oracle_ms: float
    sqlite_ms: float
    profile: dict[str, float]


@dataclass(frozen=True)
class PlannedLearningStep:
    proposal: ExperimentProposal
    step_number: int
    word: str
    rendered_sentence: str
    cached_judgment: Judgment | None
    candidates_before: int
    selection_ms: float
    profile: dict[str, float]


class QueryRetriever:
    """Generate a bounded query pool using indexed sparse observations."""

    def __init__(self, limit: int = 128) -> None:
        self.limit = limit

    def retrieve(self, db: Database, game_id: int) -> list[int]:
        game = db.game(game_id)
        if game["mode"] == "discovery" and game["seed_query_id"] is not None:
            return [int(game["seed_query_id"])]
        # Begin with queries that already touch the local population. This walks
        # indexed observations, not the entire query universe.
        rows = db.connection.execute(
            """SELECT o.query_id,COUNT(*) coverage FROM observations o
               JOIN game_candidates gc ON gc.word_id=o.word_id
               WHERE gc.game_id=? AND gc.active=1
               GROUP BY o.query_id ORDER BY coverage DESC,o.query_id LIMIT ?""",
            (game_id, self.limit),
        )
        result = [int(row[0]) for row in rows]
        if len(result) < self.limit:
            seen = set(result)
            # Bounded deterministic exploration through the indexed query PK.
            start = (int(game["seed"]) + int(game["step_count"]) * self.limit) % max(
                1, int(db.connection.execute("SELECT COALESCE(MAX(id),1) FROM queries").fetchone()[0])
            )
            samples = db.connection.execute(
                "SELECT id FROM queries WHERE id>=? ORDER BY id LIMIT ?", (start, self.limit * 2)
            )
            result.extend(int(row[0]) for row in samples if int(row[0]) not in seen and not seen.add(int(row[0])))
        return result[:self.limit]


class ExperimentSelector(Protocol):
    name: str
    def select(self, db: Database, game_id: int, query_ids: list[int]) -> ExperimentProposal: ...


class InformationGainExperimentSelector:
    """Scores a retrieved pool and jointly allocates its next unknown word."""

    name = "local-information-experiment-v1"

    def select(self, db: Database, game_id: int, query_ids: list[int]) -> ExperimentProposal:
        if not query_ids:
            raise LookupError("no queries available")
        game = db.game(game_id)
        if game["mode"] == "discovery":
            return self._select_discovery(db, game, query_ids)
        target_word_id = int(game["target_word_id"]) if game["target_word_id"] is not None else None
        selection_started = time.perf_counter()
        best: tuple[float, float, int, int] | None = None
        best_parts: tuple[float, float] = (0.0, 0.0)
        for query_id in query_ids:
            if target_word_id is not None and db.observation(query_id, target_word_id) is not None:
                continue
            row = db.connection.execute(
                """SELECT
                     SUM(CASE WHEN o.judgment=1 THEN 1 ELSE 0 END) valid,
                     SUM(CASE WHEN o.judgment=0 THEN 1 ELSE 0 END) invalid,
                     SUM(CASE WHEN o.judgment=2 THEN 1 ELSE 0 END) uncertain,
                     SUM(CASE WHEN o.judgment IS NULL THEN 1 ELSE 0 END) unknown
                   FROM game_candidates gc LEFT JOIN observations o
                     ON o.query_id=? AND o.word_id=gc.word_id
                   WHERE gc.game_id=? AND gc.active=1""", (query_id, game_id),
            ).fetchone()
            valid, invalid, uncertain, unknown = (int(value or 0) for value in row)
            utility = known_partition_utility(valid, invalid, uncertain, unknown)
            exploration = sparse_exploration_value(valid, invalid, uncertain, unknown)
            candidate = (utility, exploration, -query_id, query_id)
            if unknown and (best is None or candidate > best):
                best = candidate
                best_parts = (utility, exploration)
        if best is None:
            raise LookupError("retrieved queries have no unknown candidate pairs")
        query_id = best[3]
        if target_word_id is None:
            word_row = db.connection.execute(
                """SELECT gc.word_id, COUNT(all_o.query_id) observation_count
                   FROM game_candidates gc
                   LEFT JOIN observations selected_o ON selected_o.query_id=? AND selected_o.word_id=gc.word_id
                   LEFT JOIN observations all_o ON all_o.word_id=gc.word_id
                   WHERE gc.game_id=? AND gc.active=1 AND selected_o.word_id IS NULL
                   GROUP BY gc.word_id ORDER BY observation_count, gc.word_id LIMIT 1""", (query_id, game_id),
            ).fetchone()
            assert word_row is not None
            word_id = int(word_row[0])
            reason = "best observed partition utility/exploration value; least-observed unknown word"
        else:
            word_id = target_word_id
            reason = "best observed partition utility/exploration value for the target word"
        total_ms = (time.perf_counter() - selection_started) * 1000
        return ExperimentProposal(query_id, word_id, best_parts[0], best_parts[1], reason,
                                  len(query_ids), len(query_ids), {"selector_total_ms": total_ms})

    def _select_discovery(self, db: Database, game, query_ids: list[int]) -> ExperimentProposal:
        """Fast path: fixed query plus one uniformly sampled unknown candidate."""
        started = time.perf_counter()
        query_id = int(game["seed_query_id"])
        aggregate_started = time.perf_counter()
        counts = {int(row[0]): int(row[1]) for row in db.connection.execute(
            """SELECT o.judgment,COUNT(*) FROM observations o
               JOIN game_candidates gc ON gc.word_id=o.word_id
               WHERE o.query_id=? AND gc.game_id=? AND gc.active=1
               GROUP BY o.judgment""", (query_id, int(game["id"])),
        )}
        aggregate_ms = (time.perf_counter() - aggregate_started) * 1000
        unknown_started = time.perf_counter()
        unknown_count = int(db.connection.execute(
            """SELECT COUNT(*) FROM game_candidates gc
               WHERE gc.game_id=? AND gc.active=1 AND NOT EXISTS (
                 SELECT 1 FROM observations o WHERE o.query_id=? AND o.word_id=gc.word_id)""",
            (int(game["id"]), query_id),
        ).fetchone()[0])
        unknown_ms = (time.perf_counter() - unknown_started) * 1000
        if not unknown_count:
            raise LookupError("seed query has no unknown candidate pairs")
        # A random offset is uniform over the tied eligible set, reproducible from
        # persisted game state, and avoids lexical/ID-first sampling bias.
        rng = random.Random(f"{int(game['seed'])}:{int(game['step_count'])}:{query_id}")
        offset = rng.randrange(unknown_count)
        word_started = time.perf_counter()
        word_row = db.connection.execute(
            """SELECT gc.word_id FROM game_candidates gc
               WHERE gc.game_id=? AND gc.active=1 AND NOT EXISTS (
                 SELECT 1 FROM observations o WHERE o.query_id=? AND o.word_id=gc.word_id)
               ORDER BY gc.word_id LIMIT 1 OFFSET ?""", (int(game["id"]), query_id, offset),
        ).fetchone()
        word_ms = (time.perf_counter() - word_started) * 1000
        assert word_row is not None
        valid, invalid, uncertain = counts.get(1, 0), counts.get(0, 0), counts.get(2, 0)
        utility = known_partition_utility(valid, invalid, uncertain, unknown_count)
        exploration = sparse_exploration_value(valid, invalid, uncertain, unknown_count)
        total_ms = (time.perf_counter() - started) * 1000
        profile = {
            "candidate_loading_ms": 0.0,
            "observation_aggregate_ms": aggregate_ms,
            "partition_ms": 0.0,
            "unknown_lookup_ms": unknown_ms,
            "word_selection_ms": word_ms,
            "membership_estimation_ms": 0.0,
            "proposal_ms": max(0.0, total_ms - aggregate_ms - unknown_ms - word_ms),
            "selector_total_ms": total_ms,
            "unknown_candidates": float(unknown_count),
            "sample_offset": float(offset),
        }
        return ExperimentProposal(query_id, int(word_row[0]), utility, exploration,
            "seed-query exploration; uniformly sampled tied unknown using deterministic game seed",
            1, 1, profile)


class LatentActiveExperimentSelector:
    """Production word learner backed by the shared latent acquisition policy."""
    def __init__(self, db: Database, strategy: str = "active-latent",
                 progress: bool = False) -> None:
        self.db, self.strategy = db, strategy
        self.progress = progress
        self.name = f"latent-{strategy}-v1"
        self.space = None
        self.fallback = InformationGainExperimentSelector()

    def select(self, db: Database, game_id: int, query_ids: list[int]) -> ExperimentProposal:
        from ..evaluation.active_endpoint_acquisition import choose_query
        game = db.game(game_id)
        word_id = int(game["target_word_id"])
        if self.space is None:
            from ..representation.latent import LatentMembershipModel
            self.space = LatentMembershipModel(
                db, excluded_word_ids=(word_id,), progress=self.progress)
        candidates = [query for query in query_ids if query in self.space.model.qi
                      and db.observation(query, word_id) is None]
        if not candidates:
            return self.fallback.select(db, game_id, query_ids)
        revealed = [(word_id, int(row["query_id"]), int(row["judgment"])) for row in
                    db.connection.execute(
                        "SELECT query_id,judgment FROM observations WHERE word_id=? AND judgment IN (0,1)",
                        (word_id,)) if int(row["query_id"]) in self.space.model.qi]
        rng = random.Random(f"{int(game['seed'])}:{int(game['step_count'])}:{word_id}:{self.strategy}")
        query_id = choose_query(self.strategy, self.space.model, candidates, revealed,
                                self.space.rank, rng)
        probability = self.space.estimate(word_id, query_id).probability_valid
        return ExperimentProposal(query_id, word_id, 0.0, 1.0,
            f"{self.strategy} latent predictive-value acquisition; prior={probability}",
            len(query_ids), len(candidates), {"latent_supported_candidates": float(len(candidates))})


class LearningGame:
    def __init__(self, db: Database, game_id: int, oracle: GrammarOracle,
                 retriever: QueryRetriever | None = None,
                 selector: ExperimentSelector | None = None) -> None:
        self.db, self.id, self.oracle = db, game_id, oracle
        self.row = db.game(game_id)
        self.retriever = retriever or QueryRetriever()
        self.selector = selector or InformationGainExperimentSelector()

    @classmethod
    def create(cls, db: Database, name: str, mode: str, oracle: GrammarOracle,
               population_id: int, seed: int = 0, seed_query_id: int | None = None,
               target_word_id: int | None = None, retrieval_limit: int = 128) -> "LearningGame":
        if mode == "discovery" and seed_query_id is None:
            raise ValueError("discovery games require a seed_query_id")
        if mode == "word-identification" and target_word_id is None:
            raise ValueError("word-identification games require a target_word_id")
        selector = InformationGainExperimentSelector()
        game_id = db.create_game(name, mode, population_id, selector.name, seed,
                                 seed_query_id, target_word_id, {"retrieval_limit": retrieval_limit})
        return cls(db, game_id, oracle, QueryRetriever(retrieval_limit), selector)

    def step(self) -> LearningStepResult:
        if self.row["status"] != "active":
            raise RuntimeError(f"game is {self.row['status']}")
        started = time.perf_counter()
        query_ids = self.retriever.retrieve(self.db, self.id)
        retrieval_ms = (time.perf_counter() - started) * 1000
        selector_started = time.perf_counter()
        proposal = self.selector.select(self.db, self.id, query_ids)
        selector_ms = (time.perf_counter() - selector_started) * 1000
        selection_ms = (time.perf_counter() - started) * 1000
        profile = {"query_retrieval_ms": retrieval_ms, **proposal.profile,
                   "python_processing_ms": max(0.0, selector_ms - proposal.profile.get("selector_total_ms", selector_ms))}
        word = str(self.db.connection.execute("SELECT text FROM words WHERE id=?", (proposal.word_id,)).fetchone()[0])
        rendered = substitute(self.db, proposal.query_id, word)
        cached_judgment = self.db.observation(proposal.query_id, proposal.word_id)
        oracle_started = time.perf_counter()
        judgment = cached_judgment if cached_judgment is not None else self.oracle.judge(rendered)
        oracle_ms = (time.perf_counter() - oracle_started) * 1000
        cached = cached_judgment is not None
        if not cached:
            self.db.store_observation(proposal.query_id, proposal.word_id, judgment,
                                      self.oracle.name, self.oracle.version)
        before = self.db.game_candidate_count(self.id)
        step = int(self.row["step_count"]) + 1
        sqlite_started = time.perf_counter()
        with self.db.transaction():
            eliminated: list[tuple[int, str]] = []
            if self.row["mode"] == "word-identification" and judgment is not Judgment.UNCERTAIN:
                # Retain UNKNOWN candidates. Eliminate only candidates with explicit contradictory evidence.
                opposite = Judgment.INVALID if judgment is Judgment.VALID else Judgment.VALID
                eliminated = [(int(row[0]), "known_query_contradiction") for row in self.db.connection.execute(
                    """SELECT gc.word_id FROM game_candidates gc JOIN observations o ON o.word_id=gc.word_id
                       WHERE gc.game_id=? AND gc.active=1 AND o.query_id=? AND o.judgment=?""",
                    (self.id, proposal.query_id, int(opposite)),
                )]
                self.db.connection.executemany(
                    "UPDATE game_candidates SET active=0 WHERE game_id=? AND word_id=?",
                    ((self.id, word_id) for word_id, _ in eliminated),
                )
                self.db.connection.executemany(
                    """INSERT INTO game_candidate_deltas(game_id,step,word_id,new_active,basis,query_id)
                       VALUES (?,?,?,0,?,?)""",
                    ((self.id, step, word_id, basis, proposal.query_id) for word_id, basis in eliminated),
                )
            # Discovery records membership evidence for its seed context. Without
            # a generalization model it does not claim population-wide narrowing.
            after = self.db.game_candidate_count(self.id)
            self.db.connection.execute(
                "INSERT INTO game_constraints(game_id,step,query_id,word_id,judgment) VALUES (?,?,?,?,?)",
                (self.id, step, proposal.query_id, proposal.word_id, int(judgment)),
            )
            self.db.connection.execute(
                """INSERT INTO game_steps(game_id,step,query_id,word_id,rendered_sentence,judgment,cached,
                   candidates_before,candidates_after,expected_utility,exploration_value,selection_reason,retrieval_count,
                   queries_scored,selection_ms,oracle_ms,sqlite_ms,profile_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                (self.id, step, proposal.query_id, proposal.word_id, rendered, int(judgment), int(cached),
                 before, after, proposal.expected_utility, proposal.exploration_value, proposal.reason,
                 proposal.retrieval_count, proposal.queries_scored, selection_ms, oracle_ms, 0.0,
                 json.dumps(profile, sort_keys=True)),
            )
            self.db.connection.execute(
                "UPDATE learning_games SET step_count=?,updated_at=CURRENT_TIMESTAMP WHERE id=?", (step, self.id),
            )
        self.row = self.db.game(self.id)
        sqlite_ms = (time.perf_counter() - sqlite_started) * 1000
        self.db.connection.execute(
            "UPDATE game_steps SET sqlite_ms=? WHERE game_id=? AND step=?", (sqlite_ms, self.id, step)
        )
        self.db.connection.commit()
        return LearningStepResult(self.id, step, proposal.query_id, proposal.word_id, word, rendered,
            judgment, cached, before, after, proposal.expected_utility, proposal.exploration_value,
            proposal.reason, proposal.retrieval_count, proposal.queries_scored, selection_ms, oracle_ms,
            sqlite_ms, profile)

    def plan_step(self) -> PlannedLearningStep:
        """Freeze the next experiment without calling the oracle or mutating SQLite."""
        if self.row["status"] != "active":
            raise RuntimeError(f"game is {self.row['status']}")
        started = time.perf_counter()
        query_ids = self.retriever.retrieve(self.db, self.id)
        retrieval_ms = (time.perf_counter() - started) * 1000
        selector_started = time.perf_counter()
        proposal = self.selector.select(self.db, self.id, query_ids)
        selector_ms = (time.perf_counter() - selector_started) * 1000
        selection_ms = (time.perf_counter() - started) * 1000
        profile = {"query_retrieval_ms": retrieval_ms, **proposal.profile,
                   "python_processing_ms": max(0.0, selector_ms - proposal.profile.get("selector_total_ms", selector_ms))}
        word = str(self.db.connection.execute("SELECT text FROM words WHERE id=?", (proposal.word_id,)).fetchone()[0])
        return PlannedLearningStep(proposal, int(self.row["step_count"]) + 1, word,
            substitute(self.db, proposal.query_id, word), self.db.observation(proposal.query_id, proposal.word_id),
            self.db.game_candidate_count(self.id), selection_ms, profile)

    def complete_planned(self, plan: PlannedLearningStep, judgment: Judgment,
                         *, cached: bool, oracle_ms: float) -> LearningStepResult:
        """Persist a frozen experiment result on the SQLite-owning thread."""
        proposal, step, before = plan.proposal, plan.step_number, plan.candidates_before
        if not cached:
            self.db.store_observation(proposal.query_id, proposal.word_id, judgment,
                                      self.oracle.name, self.oracle.version)
        sqlite_started = time.perf_counter()
        with self.db.transaction():
            if self.row["mode"] == "word-identification" and judgment is not Judgment.UNCERTAIN:
                opposite = Judgment.INVALID if judgment is Judgment.VALID else Judgment.VALID
                eliminated = [int(row[0]) for row in self.db.connection.execute(
                    """SELECT gc.word_id FROM game_candidates gc JOIN observations o ON o.word_id=gc.word_id
                       WHERE gc.game_id=? AND gc.active=1 AND o.query_id=? AND o.judgment=?""",
                    (self.id, proposal.query_id, int(opposite)))]
                self.db.connection.executemany("UPDATE game_candidates SET active=0 WHERE game_id=? AND word_id=?",
                                               ((self.id, word_id) for word_id in eliminated))
                self.db.connection.executemany(
                    """INSERT INTO game_candidate_deltas(game_id,step,word_id,new_active,basis,query_id)
                       VALUES (?,?,?,0,'known_query_contradiction',?)""",
                    ((self.id, step, word_id, proposal.query_id) for word_id in eliminated))
            after = self.db.game_candidate_count(self.id)
            self.db.connection.execute(
                "INSERT INTO game_constraints(game_id,step,query_id,word_id,judgment) VALUES (?,?,?,?,?)",
                (self.id, step, proposal.query_id, proposal.word_id, int(judgment)))
            self.db.connection.execute(
                """INSERT INTO game_steps(game_id,step,query_id,word_id,rendered_sentence,judgment,cached,
                   candidates_before,candidates_after,expected_utility,exploration_value,selection_reason,retrieval_count,
                   queries_scored,selection_ms,oracle_ms,sqlite_ms,profile_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                (self.id, step, proposal.query_id, proposal.word_id, plan.rendered_sentence, int(judgment), int(cached),
                 before, after, proposal.expected_utility, proposal.exploration_value, proposal.reason,
                 proposal.retrieval_count, proposal.queries_scored, plan.selection_ms, oracle_ms, 0.0,
                 json.dumps(plan.profile, sort_keys=True)))
            self.db.connection.execute("UPDATE learning_games SET step_count=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                                       (step, self.id))
        sqlite_ms = (time.perf_counter() - sqlite_started) * 1000
        self.db.connection.execute("UPDATE game_steps SET sqlite_ms=? WHERE game_id=? AND step=?", (sqlite_ms, self.id, step))
        self.db.connection.commit()
        self.row = self.db.game(self.id)
        return LearningStepResult(self.id, step, proposal.query_id, proposal.word_id, plan.word,
            plan.rendered_sentence, judgment, cached, before, after, proposal.expected_utility,
            proposal.exploration_value, proposal.reason, proposal.retrieval_count, proposal.queries_scored,
            plan.selection_ms, oracle_ms, sqlite_ms, plan.profile)
