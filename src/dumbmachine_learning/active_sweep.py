from __future__ import annotations
from forbantearny.config import resource_path

import json
import random
import statistics
import time
from collections import Counter
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from scipy.special import expit
from tqdm import tqdm

from .db.database import Database
from .models import Judgment
from .oracle.base import GrammarOracle
from .oracle.execution import OracleWorkItem, OracleWorkResult, execute_bounded
from .queries.generation import substitute
from .representation.latent import LatentMembershipModel


@dataclass(frozen=True)
class SweepCandidate:
    word_id: int
    query_id: int
    mode: str
    selection_origin: str
    fallback_reason: str | None
    centered_axis: str
    probability: float | None
    score: float | None
    word_support: int
    query_support: int


@dataclass(frozen=True)
class ActiveSweepResult:
    run_id: int
    report_path: Path
    json_path: Path
    new_judgments: int


class ActiveSweep:
    """Batched, resumable acquisition over a sparse word/query graph."""
    def __init__(self, db: Database, oracle: GrammarOracle) -> None:
        self.db, self.oracle = db, oracle
        self._last_pool_diagnostics: dict[str, int] = {}
        self._last_selection_funnel: dict = {}
        self._query_cursor: tuple[int, int] | None = None
        self._previous_query_window: set[int] = set()
        self._query_windows_visited = 0
        self._word_bootstrap_cursor = 0

    def create(self, judgments: int, workers: int = 10, seed: int = 42,
               exploration: float = .15, refit_every: int = 100, rank: int = 3,
               output: Path | None = None, pool_size: int = 96,
               aggressive_word_frontier: bool = False,
               word_frontier_target: int = 48) -> int:
        if judgments < 1 or workers < 1 or refit_every < 1 or rank < 1 or word_frontier_target < 1:
            raise ValueError("judgments, workers, refit-every, and rank must be positive")
        if not 0 <= exploration <= 1:
            raise ValueError("exploration must be between zero and one")
        config = {"judgments": judgments, "workers": workers, "seed": seed,
                  "exploration": exploration, "refit_every": refit_every,
                  "rank": rank, "pool_size": pool_size,
                  "aggressive_word_frontier": aggressive_word_frontier,
                  "word_frontier_target": word_frontier_target,
                  "global_judgment_start": int(self.db.connection.execute(
                      "SELECT COUNT(*) FROM observations").fetchone()[0])}
        cursor = self.db.connection.execute(
            """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,oracle_version,config_json,report_path)
               VALUES ('active-sweep',?,?,?,?,?,?,?)""",
            (seed, judgments, refit_every, self.oracle.name, self.oracle.version,
             json.dumps(config, sort_keys=True), str(output) if output else None))
        self.db.connection.commit()
        return int(cursor.lastrowid)

    def diagnose(self, *, batches: int = 3, active_slots: int = 17, rank: int = 3,
                 pool_size: int = 96, output: Path | None = None,
                 progress: bool = True) -> tuple[dict, Path]:
        """Exercise production active acquisition without oracle calls or persistent plans."""
        if batches < 1 or active_slots < 1 or rank < 1 or pool_size < 1:
            raise ValueError("batches, active-slots, rank, and pool-size must be positive")
        observations_before = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM observations").fetchone()[0])
        space = LatentMembershipModel(
            self.db, rank=rank, min_word_observations=50,
            min_query_observations=5, progress=progress)
        words, word_diagnostics = self._endpoint_pool(
            "word", pool_size, set(), space.model.words, space.model.queries,
            space.min_word_observations)
        adaptable_words_in_pool = sum(word not in set(space.model.words) for word in words)
        bootstrap_preview, bootstrap_diagnostics = self._bootstrap_word_candidates(
            space, min(active_slots, max(1, active_slots // 4)), set(), 0)
        pool = {
            "eligible_words": word_diagnostics["eligible"],
            "raw_sparse_words": word_diagnostics["raw_considered"],
            "established_words": word_diagnostics["established"],
            "established_queries": len(space.model.queries),
            "sampled_words": len(words),
            "adaptable_words_in_candidate_pool": adaptable_words_in_pool,
            "word_frontier_starved": adaptable_words_in_pool == 0,
            "raw_words_available_for_bootstrap": bootstrap_diagnostics["raw_available"],
            "bootstrap_words_previewed": len(bootstrap_preview),
            "bootstrap_anchor_queries": bootstrap_diagnostics["anchor_queries"],
        }
        word_support = self._supports("word", words)
        reserved: set[tuple[int, int]] = set()
        attempts, reasons = [], Counter()
        cursor = None
        previous_queries: set[int] = set()
        for batch in range(1, batches + 1):
            queries, query_diagnostics, cursor = self._query_endpoint_pool(
                pool_size, set(), space.model.queries, space.model.words,
                space.min_query_observations, words, reserved, cursor,
                refresh_eligible=(batch == 1))
            pool.update({
                "eligible_queries": query_diagnostics["eligible"],
                "raw_sparse_queries": query_diagnostics["raw_considered"],
                "sampled_queries": len(queries),
                "query_windows_examined": query_diagnostics["windows_examined"],
                "exhausted_queries_skipped": query_diagnostics["exhausted_skipped"],
                "pairable_queries_collected": query_diagnostics["pairable_collected"],
                "query_population_exhausted": query_diagnostics["population_exhausted"],
            })
            current_queries = set(queries)
            retained_queries = len(current_queries & previous_queries)
            fresh_queries = len(current_queries - previous_queries)
            replaced_queries = len(previous_queries - current_queries)
            query_support = self._supports("query", queries)
            selected, funnel = self._bulk_active_candidates(
                space, words, queries, word_support, query_support,
                reserved, active_slots, diagnostics=True)
            reserved.update((item.word_id, item.query_id) for item in selected)
            failed = active_slots - len(selected)
            reason = self._fallback_reason(pool, funnel) if failed else None
            if reason:
                reasons[reason] += failed
            attempts.append({"batch": batch, "requested_active_slots": active_slots,
                             "filled_active_slots": len(selected), "failed_slots": failed,
                             "fallback_reason": reason,
                             "word_centered_selected": sum(item.centered_axis == "word"
                                                           for item in selected),
                             "query_centered_selected": sum(item.centered_axis == "query"
                                                            for item in selected),
                             "traversal": {
                                 "cursor": ({"support": cursor[0], "query_id": cursor[1]}
                                            if cursor else None),
                                 "windows_examined": query_diagnostics["windows_examined"],
                                 "exhausted_queries_skipped": query_diagnostics["exhausted_skipped"],
                                 "pairable_queries_collected": query_diagnostics["pairable_collected"],
                                 "population_exhausted": query_diagnostics["population_exhausted"],
                                 "retained_queries": retained_queries,
                                 "fresh_queries": fresh_queries,
                                 "replaced_queries": replaced_queries,
                                 "candidate_query_count": len(current_queries),
                                 "candidate_query_id_min": min(current_queries) if current_queries else None,
                                 "candidate_query_id_max": max(current_queries) if current_queries else None,
                             },
                             "funnel": funnel})
            previous_queries = current_queries
        observations_after = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM observations").fetchone()[0])
        first = attempts[0]["funnel"]
        traversal_advanced = len({(item["traversal"]["cursor"] or {}).get("query_id")
                                  for item in attempts}) > 1
        persistent_plans = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM active_sweep_pairs WHERE status='planned'").fetchone()[0])
        report = {
            "report_format_version": 1,
            "created_at": datetime.now(timezone.utc).isoformat(),
            "configuration": {"batches": batches, "active_slots": active_slots,
                              "rank": rank, "pool_size": pool_size},
            "zero_oracle_calls": True,
            "observations_before": observations_before,
            "observations_after": observations_after,
            "observations_unchanged": observations_before == observations_after,
            "planner_starvation_reproduced": any(item["failed_slots"] for item in attempts),
            "requested_active_slots": batches * active_slots,
            "filled_active_slots": sum(item["filled_active_slots"] for item in attempts),
            "failed_active_slots": sum(item["failed_slots"] for item in attempts),
            "fallback_reasons": dict(reasons),
            "endpoint_state": pool,
            "word_bootstrap_preview": [{"word_id": item.word_id, "query_id": item.query_id,
                                         "anchor_discrimination_score": item.score}
                                        for item in bootstrap_preview],
            "window_rotation": {
                "windows_visited": len(attempts),
                "fresh_queries_after_first_window": sum(
                    item["traversal"]["fresh_queries"] for item in attempts[1:]),
                "maximum_consecutive_overlap": max(
                    (item["traversal"]["retained_queries"] for item in attempts[1:]),
                    default=0),
                "minimum_consecutive_replacement": min(
                    (item["traversal"]["replaced_queries"] for item in attempts[1:]),
                    default=0),
            },
            "eligible_but_unpairable_in_sample": {
                "words": first["word_pairability"]["zero"],
                "queries": first["query_pairability"]["zero"],
                "sampled_words": pool["sampled_words"],
                "sampled_queries": pool["sampled_queries"],
            },
            "collapse_stage": ("eligible query population exhausted against usable words"
                               if pool.get("query_population_exhausted")
                               and any(item["failed_slots"] for item in attempts) else
                               "No complete collapse in the attempted batches"),
            "attempts": attempts,
            "bookkeeping_checks": {
                "persistent_plans_considered": False,
                "cross_run_reservations_considered": False,
                "persistent_planned_rows_in_database": persistent_plans,
                "production_reservations_are_run_local": True,
                "completed_pairs_block_only_via_canonical_observations": True,
                "simulation_reservations": len(reserved),
                "query_traversal_advanced": traversal_advanced,
            },
            "diagnosis": ("Query traversal advanced through later eligible windows and skipped "
                          "locally exhausted endpoints. See attempts for any genuine exhaustion."),
        }
        if observations_before != observations_after:
            raise RuntimeError("diagnostic unexpectedly changed observation count")
        path = output or (resource_path('data') / 'reports') / (
            f"active-planner-diagnostic-{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}.json")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(report, indent=2), encoding="utf-8")
        return report, path

    def run(self, run_id: int, *, workers: int | None = None,
            output: Path | None = None, progress: bool = True) -> ActiveSweepResult:
        run = self.db.connection.execute("SELECT * FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        if run is None or run["kind"] != "active-sweep":
            raise KeyError(f"unknown active sweep {run_id}")
        config = json.loads(run["config_json"])
        if workers is not None:
            config["workers"] = workers
        if "global_judgment_start" not in config:
            completed_before_logging = int(self.db.connection.execute(
                "SELECT COUNT(*) FROM active_sweep_pairs WHERE run_id=? AND status='complete'",
                (run_id,)).fetchone()[0])
            config["global_judgment_start"] = max(0, int(self.db.connection.execute(
                "SELECT COUNT(*) FROM observations").fetchone()[0]) - completed_before_logging)
        global_judgment_start = int(config["global_judgment_start"])
        workers = int(config["workers"])
        budget, seed = int(config["judgments"]), int(config["seed"])
        exploration, refit_every = float(config["exploration"]), int(config["refit_every"])
        rank, pool_size = int(config["rank"]), int(config.get("pool_size", 96))
        aggressive_word_frontier = bool(config.get("aggressive_word_frontier", False))
        word_frontier_target = int(config.get("word_frontier_target", 48))
        stored_cursor = config.get("query_traversal_cursor")
        self._query_cursor = ((int(stored_cursor["support"]), int(stored_cursor["query_id"]))
                              if stored_cursor else None)
        self._previous_query_window = {int(query) for query in config.get("last_query_window", [])}
        self._query_windows_visited = int(config.get("query_windows_visited", 0))
        self._word_bootstrap_cursor = int(config.get("word_bootstrap_cursor", 0))
        self.db.connection.execute(
            "UPDATE experiment_runs SET status='active',config_json=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
            (json.dumps(config, sort_keys=True), run_id))
        self.db.connection.commit()
        started = time.perf_counter()
        counts = self._counts(run_id)
        initial_complete = counts["complete"]
        bar = tqdm(total=budget, initial=counts["complete"], desc=f"Active sweep {run_id}",
                   unit="judgment", disable=not progress, dynamic_ncols=True)
        rng = random.Random(f"active-sweep:{seed}:{run_id}")
        refits = 0
        total_refits = int(config.get("refits_completed", 0))
        established_words_current = len(config.get("starting_established_word_ids", []))
        promoted_words_current = 0
        adaptable_words_current = int(
            config.get("latest_pool_diagnostics", {}).get("adaptable_words_in_candidate_pool", 0))
        word_support_median_current = config.get(
            "latest_pool_diagnostics", {}).get("adaptable_support_median", 0)
        space = None
        completed_at_fit = -1
        batch_number = int(self.db.connection.execute(
            "SELECT COALESCE(MAX(batch),0) FROM active_sweep_pairs WHERE run_id=?", (run_id,)).fetchone()[0])
        frontier_words, frontier_queries = self._frontier(run_id)
        try:
            while counts["complete"] < budget:
                pending = self._pending(run_id)
                if not pending:
                    if space is None or counts["complete"] - completed_at_fit >= refit_every:
                        bar.set_postfix(stage="refitting latent model", refits=refits, refresh=True)
                        try:
                            space = LatentMembershipModel(
                                self.db, rank=rank, min_word_observations=50,
                                min_query_observations=5, progress=progress)
                        except ValueError:
                            space = None
                        completed_at_fit = counts["complete"]
                        refits += 1
                        total_refits += 1
                        config["refits_completed"] = total_refits
                        if space is not None:
                            lifecycle = self._established_word_lifecycle(space, config)
                            established_words_current = lifecycle["ending_established_words"]
                            promoted_words_current = lifecycle["promotions_during_run"]
                            history = config.setdefault("established_word_history", [])
                            point = {"judgments": counts["complete"],
                                     "established_words": len(space.model.words),
                                     "refit_number": total_refits}
                            if not history or history[-1] != point:
                                history.append(point)
                        self.db.connection.execute(
                            "UPDATE experiment_runs SET config_json=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                            (json.dumps(config, sort_keys=True), run_id))
                        self.db.connection.commit()
                    until_refit = max(1, refit_every - (counts["complete"] - completed_at_fit))
                    batch_size = min(budget - counts["complete"], workers * 2, until_refit)
                    batch_number += 1
                    candidates = self._select_batch(space, batch_size, exploration, rng, pool_size,
                                                    frontier_words, frontier_queries, run_id, batch_number,
                                                    (lambda diagnostics: tqdm.write(
                                                        "Active pool: "
                                                        f"adaptable sparse words={diagnostics['eligible_words']}, "
                                                        f"adaptable sparse queries={diagnostics['eligible_queries']}, "
                                                        f"established words={diagnostics['established_words']}, "
                                                        f"established queries={diagnostics['established_queries']}, "
                                                        f"word cohort={diagnostics['adaptable_words_in_candidate_pool']}, "
                                                        f"word support median={diagnostics['adaptable_support_median']}"))
                                                    if progress else None,
                                                    aggressive_word_frontier,
                                                    word_frontier_target)
                    if self._last_pool_diagnostics:
                        adaptable_words_current = int(
                            self._last_pool_diagnostics.get("adaptable_words_in_candidate_pool", 0))
                        word_support_median_current = self._last_pool_diagnostics.get(
                            "adaptable_support_median", 0)
                        config["latest_pool_diagnostics"] = self._last_pool_diagnostics
                        config["pool_rebuilds"] = int(config.get("pool_rebuilds", 0)) + 1
                        self.db.connection.execute(
                            "UPDATE experiment_runs SET config_json=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                            (json.dumps(config, sort_keys=True), run_id))
                        self.db.connection.commit()
                        bar.set_postfix(stage="candidate pool", **self._last_pool_diagnostics,
                                        refresh=True)
                    if not candidates:
                        raise LookupError("could not find any unobserved candidate pairs")
                    self._persist_plan(run_id, batch_number, candidates)
                    if self._query_cursor is not None:
                        config["query_traversal_cursor"] = {
                            "support": self._query_cursor[0], "query_id": self._query_cursor[1]}
                        config["last_query_window"] = sorted(self._previous_query_window)
                        config["query_windows_visited"] = self._query_windows_visited
                        config["word_bootstrap_cursor"] = self._word_bootstrap_cursor
                        self.db.connection.execute(
                            "UPDATE experiment_runs SET config_json=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                            (json.dumps(config, sort_keys=True), run_id))
                        self.db.connection.commit()
                    pending = self._pending(run_id)
                bar.set_postfix(stage=f"batch {batch_number}", VALID=counts["valid"],
                                INVALID=counts["invalid"], UNCERTAIN=counts["uncertain"],
                                active=counts["active"], planned_explore=counts["planned_explore"],
                                fallback_explore=counts["fallback_explore"],
                                word_bootstrap=counts["word_bootstrap"],
                                word_development=counts["word_development"],
                                adaptable_words=adaptable_words_current,
                                established_words=established_words_current,
                                promoted_words=promoted_words_current,
                                word_support_med=word_support_median_current, refits=refits,
                                refresh=True)
                by_ordinal = {int(row["ordinal"]): row for row in pending}

                def items():
                    for row in pending:
                        word_id, query_id = int(row["word_id"]), int(row["query_id"])
                        if self.db.observation(query_id, word_id) is not None:
                            self.db.connection.execute(
                                "UPDATE active_sweep_pairs SET status='failed',error='pair already observed before dispatch' WHERE run_id=? AND ordinal=?",
                                (run_id, int(row["ordinal"])))
                            self.db.connection.commit()
                            continue
                        word = str(self.db.connection.execute(
                            "SELECT text FROM words WHERE id=?", (word_id,)).fetchone()[0])
                        yield OracleWorkItem(None, None, query_id, word_id,
                                             substitute(self.db, query_id, word), int(row["ordinal"]))

                def completed(result: OracleWorkResult, _completion: int) -> None:
                    nonlocal counts
                    row = by_ordinal[result.work_item.planned_ordinal]
                    if result.judgment is None:
                        self.db.connection.execute(
                            """UPDATE active_sweep_pairs SET status='failed',attempts=?,retry_attempts=?,
                               oracle_seconds=?,error=? WHERE run_id=? AND ordinal=?""",
                            (result.attempts, result.retry_attempts, result.oracle_seconds, result.error,
                             run_id, result.work_item.planned_ordinal))
                        self.db.connection.commit()
                        return
                    with self.db.transaction():
                        cursor = self.db.connection.execute(
                            """INSERT OR IGNORE INTO observations(query_id,word_id,judgment,oracle,oracle_version)
                               VALUES (?,?,?,?,?)""", (result.work_item.query_id, result.work_item.word_id,
                               int(result.judgment), self.oracle.name, self.oracle.version))
                        if not cursor.rowcount:
                            self.db.connection.execute(
                                "UPDATE active_sweep_pairs SET status='failed',error='observation appeared during dispatch' WHERE run_id=? AND ordinal=?",
                                (run_id, result.work_item.planned_ordinal))
                            return
                        self.db.connection.execute(
                            """UPDATE active_sweep_pairs SET status='complete',judgment=?,attempts=?,retry_attempts=?,
                               oracle_seconds=?,completed_at=CURRENT_TIMESTAMP WHERE run_id=? AND ordinal=?""",
                            (int(result.judgment), result.attempts, result.retry_attempts,
                             result.oracle_seconds, run_id, result.work_item.planned_ordinal))
                        judgment_index = int(self.db.connection.execute(
                            "SELECT COALESCE(MAX(judgment_index),0)+1 FROM active_sweep_judgments WHERE run_id=?",
                            (run_id,)).fetchone()[0])
                        self.db.connection.execute(
                            """INSERT OR IGNORE INTO active_sweep_judgments(
                               run_id,judgment_index,global_judgment_index,pair_ordinal,batch,mode,
                               selection_origin,fallback_reason,centered_axis,word_id,query_id,predicted_probability,
                               acquisition_score,judgment,judgment_name,word_support_before,
                               query_support_before,refit_number,oracle_seconds,attempts,retry_attempts)
                               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                            (run_id, judgment_index, global_judgment_start + judgment_index,
                             result.work_item.planned_ordinal, int(row["batch"]), str(row["mode"]),
                             str(row["selection_origin"]), row["fallback_reason"],
                             str(row["centered_axis"]),
                             result.work_item.word_id, result.work_item.query_id,
                             row["predicted_probability"], row["acquisition_score"],
                             int(result.judgment), result.judgment.name,
                             int(row["word_support_before"]), int(row["query_support_before"]),
                             total_refits, result.oracle_seconds, result.attempts,
                             result.retry_attempts))
                    counts = self._counts(run_id)
                    if result.judgment is Judgment.VALID:
                        frontier_words.add(result.work_item.word_id)
                        frontier_queries.add(result.work_item.query_id)
                    predicted = row["predicted_probability"]
                    if predicted is not None and abs(float(predicted) - int(result.judgment)) >= .7:
                        frontier_words.add(result.work_item.word_id)
                        frontier_queries.add(result.work_item.query_id)
                    bar.update(1)
                    bar.set_postfix(VALID=counts["valid"], INVALID=counts["invalid"],
                                    UNCERTAIN=counts["uncertain"], active=counts["active"],
                                    planned_explore=counts["planned_explore"],
                                    fallback_explore=counts["fallback_explore"], words=counts["words"],
                                    word_bootstrap=counts["word_bootstrap"],
                                    word_development=counts["word_development"],
                                    adaptable_words=adaptable_words_current,
                                    established_words=established_words_current,
                                    promoted_words=promoted_words_current,
                                    word_support_med=word_support_median_current,
                                    queries=counts["queries"], batch=int(row["batch"]), refits=refits,
                                    refresh=False)

                execute_bounded(items(), self.oracle, workers, completed)
                counts = self._counts(run_id)
            payload = self._report(run_id, config, counts, refits, total_refits,
                                   counts["complete"] - initial_complete,
                                   time.perf_counter() - started, space)
            report = output or (Path(run["report_path"]) if run["report_path"] else
                                (resource_path('data') / 'reports') / f"active-sweep-run-{run_id}.txt")
            report.parent.mkdir(parents=True, exist_ok=True)
            json_path = report.with_suffix(".json")
            report.write_text(self._render(payload), encoding="utf-8")
            json_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
            self.db.connection.execute(
                """UPDATE experiment_runs SET status='complete',report_path=?,completed_at=CURRENT_TIMESTAMP,
                   updated_at=CURRENT_TIMESTAMP WHERE id=?""", (str(report), run_id))
            self.db.connection.commit()
            return ActiveSweepResult(run_id, report, json_path, counts["complete"])
        except KeyboardInterrupt:
            self.db.connection.commit()
            raise
        except BaseException:
            self.db.connection.execute(
                "UPDATE experiment_runs SET status='failed',updated_at=CURRENT_TIMESTAMP WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            bar.close()

    def _select_batch(self, space, size, exploration, rng, pool_size,
                      frontier_words, frontier_queries, run_id, batch, pool_status=None,
                      aggressive_word_frontier=False, word_frontier_target=48):
        planned = {(int(row[0]), int(row[1])) for row in self.db.connection.execute(
            "SELECT word_id,query_id FROM active_sweep_pairs WHERE run_id=? AND status='planned'", (run_id,))}
        explore_count = size if space is None else min(size, round(size * exploration))
        active_count = size - explore_count
        selected: list[SweepCandidate] = []
        if active_count:
            words, word_diagnostics = self._endpoint_pool(
                "word", pool_size, frontier_words, space.model.words, space.model.queries,
                space.min_word_observations)
            established_word_ids = set(space.model.words)
            adaptable_words_in_pool = sum(word not in established_word_ids for word in words)
            word_lane_budget = ((active_count + 1) // 2
                                if aggressive_word_frontier else max(1, active_count // 4))
            bootstrap_needed = (max(0, word_frontier_target - adaptable_words_in_pool)
                                if aggressive_word_frontier else
                                (word_lane_budget if adaptable_words_in_pool == 0 else 0))
            bootstrap_target = min(active_count, word_lane_budget, bootstrap_needed)
            bootstrap_candidates, bootstrap_diagnostics = self._bootstrap_word_candidates(
                space, bootstrap_target, planned, self._word_bootstrap_cursor)
            if bootstrap_candidates:
                self._word_bootstrap_cursor = max(
                    item.word_id for item in bootstrap_candidates)
                selected.extend(bootstrap_candidates)
            queries, query_diagnostics, self._query_cursor = self._query_endpoint_pool(
                pool_size, frontier_queries, space.model.queries, space.model.words,
                space.min_query_observations, words, planned, self._query_cursor)
            current_query_window = set(queries)
            retained_queries = len(current_query_window & self._previous_query_window)
            fresh_queries = len(current_query_window - self._previous_query_window)
            replaced_queries = len(self._previous_query_window - current_query_window)
            self._previous_query_window = current_query_window
            self._query_windows_visited += 1
            self._last_pool_diagnostics = {
                "eligible_words": word_diagnostics["eligible"],
                "eligible_queries": query_diagnostics["eligible"],
                "raw_words": word_diagnostics["raw_considered"],
                "raw_queries": query_diagnostics["raw_considered"],
                "rejected_words": word_diagnostics["no_bridge"],
                "rejected_queries": query_diagnostics["no_bridge"],
                "established_words": word_diagnostics["established"],
                "adaptable_words_in_candidate_pool": adaptable_words_in_pool,
                "established_queries": query_diagnostics["established"],
                "query_windows_examined": query_diagnostics["windows_examined"],
                "exhausted_queries_skipped": query_diagnostics["exhausted_skipped"],
                "pairable_queries_collected": query_diagnostics["pairable_collected"],
                "query_population_exhausted": query_diagnostics["population_exhausted"],
                "query_cursor_support": (self._query_cursor[0] if self._query_cursor else -1),
                "query_cursor_id": (self._query_cursor[1] if self._query_cursor else -1),
                "query_window_retained": retained_queries,
                "query_window_fresh": fresh_queries,
                "query_window_replaced": replaced_queries,
                "query_windows_visited": self._query_windows_visited,
                "raw_words_available_for_bootstrap": bootstrap_diagnostics["raw_available"],
                "raw_words_selected_for_bootstrap": len(bootstrap_candidates),
                "word_bootstrap_anchor_queries": bootstrap_diagnostics["anchor_queries"],
                "aggressive_word_frontier": int(aggressive_word_frontier),
                "word_frontier_target": word_frontier_target,
                "word_lane_active_budget": word_lane_budget if aggressive_word_frontier else 0,
            }
            word_support = self._supports("word", words)
            query_support = self._supports("query", queries)
            sparse_support = [word_support.get(word, 0) for word in words
                              if word not in established_word_ids]
            self._last_pool_diagnostics.update({
                "adaptable_support_min": min(sparse_support) if sparse_support else 0,
                "adaptable_support_median": (statistics.median(sparse_support)
                                               if sparse_support else 0),
                "adaptable_support_max": max(sparse_support) if sparse_support else 0,
            })
            if pool_status is not None:
                pool_status(self._last_pool_diagnostics)
            excluded = planned | {(item.word_id, item.query_id) for item in bootstrap_candidates}
            if aggressive_word_frontier:
                sparse_words = [word for word in words if word not in established_word_ids]
                development_request = max(0, word_lane_budget - len(bootstrap_candidates))
                development, development_funnel = self._bulk_active_candidates(
                    space, sparse_words, queries, word_support, query_support,
                    excluded, development_request, diagnostics=True)
                development = [SweepCandidate(
                    item.word_id, item.query_id, item.mode, "word-development", None, "word",
                    item.probability, item.score, item.word_support, item.query_support)
                    for item in development]
                selected.extend(development)
                excluded |= {(item.word_id, item.query_id) for item in development}
                query_request = active_count - len(selected)
                query_words = [word for word in words if word in established_word_ids]
                query_active, self._last_selection_funnel = self._bulk_active_candidates(
                    space, query_words, queries, word_support, query_support,
                    excluded, query_request, diagnostics=True)
                query_active = [SweepCandidate(
                    item.word_id, item.query_id, item.mode, "query-active", None, "query",
                    item.probability, item.score, item.word_support, item.query_support)
                    for item in query_active]
                selected.extend(query_active)
                self._last_pool_diagnostics.update({
                    "word_bootstrap_slots": len(bootstrap_candidates),
                    "word_development_slots": len(development),
                    "query_active_slots": len(query_active),
                    "word_development_selectable_pairs": development_funnel["selectable_pairs"],
                })
            else:
                active_candidates, self._last_selection_funnel = self._bulk_active_candidates(
                    space, words, queries, word_support, query_support, excluded,
                    active_count - len(bootstrap_candidates), diagnostics=True)
                selected.extend(active_candidates)
        actual_active = len(selected)
        fallback_count = active_count - actual_active
        fallback_reason = self._fallback_reason(
            self._last_pool_diagnostics, self._last_selection_funnel) if fallback_count else None
        seen = planned | {(item.word_id, item.query_id) for item in selected}
        for origin, requested in (("fallback-explore", fallback_count),
                                  ("planned-explore", explore_count)):
            added = 0
            while added < requested:
                candidate = self._random_candidate(
                    rng, seen, origin, fallback_reason if origin == "fallback-explore" else None)
                if candidate is None:
                    break
                selected.append(candidate); seen.add((candidate.word_id, candidate.query_id))
                added += 1
        while len(selected) < size:
            candidate = self._random_candidate(rng, seen)
            if candidate is None:
                break
            selected.append(candidate); seen.add((candidate.word_id, candidate.query_id))
        rng.shuffle(selected)
        return selected

    def _bulk_active_candidates(self, space, words, queries, word_support, query_support,
                                excluded, count, diagnostics=False):
        """Score one bounded endpoint cross-product and greedily choose a diverse batch."""
        word_items = [(word, parameters) for word in words
                      if (parameters := space.word_parameters(word)) is not None]
        query_items = [(query, parameters) for query in queries
                       if (parameters := space.query_parameters(query)) is not None]
        funnel = {"candidate_words": len(words), "candidate_queries": len(queries),
                  "adaptable_words": len(word_items), "adaptable_queries": len(query_items),
                  "raw_candidate_pairs": len(word_items) * len(query_items),
                  "observed_pairs": 0, "reserved_pairs": 0, "unknown_unreserved_pairs": 0,
                  "valid_probability_pairs": 0, "finite_score_pairs": 0,
                  "selectable_pairs": 0, "selected_pairs": 0,
                  "word_pairability": self._pairability_distribution([]),
                  "query_pairability": self._pairability_distribution([])}
        if not word_items or not query_items or count < 1:
            return ([], funnel) if diagnostics else []

        word_ids = [item[0] for item in word_items]
        query_ids = [item[0] for item in query_items]
        word_bias = np.asarray([item[1][0] for item in word_items])
        query_bias = np.asarray([item[1][0] for item in query_items])
        word_factors = np.stack([item[1][1] for item in word_items])
        query_factors = np.stack([item[1][1] for item in query_items])
        logits = (float(space.model.mu) + word_bias[:, None] + query_bias[None, :]
                  + word_factors @ query_factors.T)
        probabilities = expit(logits)
        word_supports = np.asarray([word_support.get(word, 0) for word in word_ids])
        query_supports = np.asarray([query_support.get(query, 0) for query in query_ids])
        under_support = (1 / np.sqrt(word_supports + 1))[:, None] + (
            1 / np.sqrt(query_supports + 1))[None, :]
        influence = 1 + .05 * (np.linalg.norm(word_factors, axis=1)[:, None]
                               + np.linalg.norm(query_factors, axis=1)[None, :])
        scores = probabilities * (1 - probabilities) * under_support * influence

        word_index = {word: index for index, word in enumerate(word_ids)}
        query_index = {query: index for index, query in enumerate(query_ids)}
        word_marks = ",".join("?" for _ in word_ids)
        query_marks = ",".join("?" for _ in query_ids)
        observed = self.db.connection.execute(
            f"SELECT word_id,query_id FROM observations WHERE word_id IN ({word_marks}) "
            f"AND query_id IN ({query_marks})", (*word_ids, *query_ids)).fetchall()
        observed_pairs = {(int(row[0]), int(row[1])) for row in observed}
        reserved_pairs = set(excluded) - observed_pairs
        observed_in_matrix = {(word, query) for word, query in observed_pairs
                              if word in word_index and query in query_index}
        reserved_in_matrix = {(word, query) for word, query in reserved_pairs
                              if word in word_index and query in query_index}
        probability_finite = np.isfinite(probabilities)
        score_finite = np.isfinite(scores)
        for word, query in observed_in_matrix | reserved_in_matrix:
            if word in word_index and query in query_index:
                scores[word_index[word], query_index[query]] = -np.inf

        selectable = np.isfinite(scores) & probability_finite
        funnel.update({
            "observed_pairs": len(observed_in_matrix),
            "reserved_pairs": len(reserved_in_matrix),
            "unknown_unreserved_pairs": int(scores.size - len(observed_in_matrix)
                                              - len(reserved_in_matrix)),
            "valid_probability_pairs": int(probability_finite.sum()),
            "finite_score_pairs": int(score_finite.sum()),
            "selectable_pairs": int(selectable.sum()),
            "word_pairability": self._pairability_distribution(selectable.sum(axis=1).tolist()),
            "query_pairability": self._pairability_distribution(selectable.sum(axis=0).tolist()),
        })

        selected = []
        word_use = np.zeros(len(word_ids))
        query_use = np.zeros(len(query_ids))
        for ordinal in range(min(count, scores.size)):
            adjusted = scores / (1 + word_use[:, None] + query_use[None, :])
            axis = "word" if ordinal % 2 == 0 else "query"
            if axis == "word":
                per_endpoint = np.max(adjusted, axis=1)
                word_position = int(np.argmax(per_endpoint))
                query_position = int(np.argmax(adjusted[word_position]))
                best = per_endpoint[word_position]
            else:
                per_endpoint = np.max(adjusted, axis=0)
                query_position = int(np.argmax(per_endpoint))
                word_position = int(np.argmax(adjusted[:, query_position]))
                best = per_endpoint[query_position]
            if not np.isfinite(best):
                break
            word, query = word_ids[word_position], query_ids[query_position]
            selected.append(SweepCandidate(
                word, query, "active", "active", None, axis,
                float(probabilities[word_position, query_position]),
                float(scores[word_position, query_position]), int(word_supports[word_position]),
                int(query_supports[query_position])))
            scores[word_position, query_position] = -np.inf
            word_use[word_position] += 1
            query_use[query_position] += 1
        funnel["selected_pairs"] = len(selected)
        return (selected, funnel) if diagnostics else selected

    @staticmethod
    def _pairability_distribution(values):
        return {"zero": sum(value == 0 for value in values),
                "one": sum(value == 1 for value in values),
                "two_to_five": sum(2 <= value <= 5 for value in values),
                "six_to_twenty": sum(6 <= value <= 20 for value in values),
                "over_twenty": sum(value > 20 for value in values)}

    @staticmethod
    def _established_word_lifecycle(space, config):
        current = {int(word) for word in space.model.words}
        if "starting_established_word_ids" not in config:
            config["starting_established_word_ids"] = sorted(current)
        starting = {int(word) for word in config["starting_established_word_ids"]}
        return {"starting_established_words": len(starting),
                "ending_established_words": len(current),
                "promotions_during_run": len(current - starting)}

    @staticmethod
    def _fallback_reason(pool, funnel):
        if (pool.get("query_population_exhausted")
                and not pool.get("pairable_queries_collected")):
            return "eligible_query_population_exhausted_for_usable_words"
        if not pool.get("eligible_words") and not pool.get("established_words"):
            return "no_usable_word_endpoints"
        if not pool.get("eligible_queries") and not pool.get("established_queries"):
            return "no_usable_query_endpoints"
        if not funnel.get("adaptable_words"):
            return "word_endpoint_adaptation_unavailable"
        if not funnel.get("adaptable_queries"):
            return "query_endpoint_adaptation_unavailable"
        if not funnel.get("unknown_unreserved_pairs"):
            if funnel.get("reserved_pairs"):
                return "all_candidate_pairs_reserved"
            return "all_candidate_pairs_observed"
        if not funnel.get("valid_probability_pairs"):
            return "no_finite_candidate_probabilities"
        if not funnel.get("finite_score_pairs"):
            return "no_finite_acquisition_scores"
        if not funnel.get("selectable_pairs"):
            return "candidate_list_empty_after_unknown_filtering"
        return "batch_quota_could_not_be_filled"

    def _endpoint_pool(self, axis, size, frontier, established, opposite_established, threshold):
        column = "word_id" if axis == "word" else "query_id"
        opposite_column = "query_id" if axis == "word" else "word_id"
        established_set = set(established)
        self.db.connection.execute(
            "CREATE TEMP TABLE IF NOT EXISTS active_sweep_background_ids "
            "(id INTEGER PRIMARY KEY) WITHOUT ROWID")
        self.db.connection.execute("DELETE FROM active_sweep_background_ids")
        self.db.connection.executemany(
            "INSERT INTO active_sweep_background_ids(id) VALUES (?)",
            ((int(endpoint),) for endpoint in opposite_established))
        frontier_ids = sorted(set(frontier))
        frontier_clause = (f"e.id IN ({','.join('?' for _ in frontier_ids)})"
                           if frontier_ids else "0")
        rows = self.db.connection.execute(
            f"""WITH endpoint_support AS (
                    SELECT {column} id,COUNT(*) support
                    FROM observations
                    WHERE judgment IN (0,1)
                    GROUP BY {column}
                    HAVING COUNT(*)<?
                ), bridged AS (
                    SELECT DISTINCT o.{column} id
                    FROM active_sweep_background_ids background
                    JOIN observations o ON o.{opposite_column}=background.id
                    WHERE o.judgment IN (0,1)
                ), eligible AS (
                    SELECT support.id,support.support
                    FROM endpoint_support support
                    JOIN bridged ON bridged.id=support.id
                )
                SELECT e.id,e.support,
                       (SELECT COUNT(*) FROM endpoint_support) raw_count,
                       (SELECT COUNT(*) FROM eligible) eligible_count
                FROM (SELECT 1) seed LEFT JOIN eligible e ON 1=1
                ORDER BY CASE WHEN {frontier_clause} THEN 0 ELSE 1 END,e.support,e.id
                LIMIT ?""", (threshold, *frontier_ids, size)).fetchall()
        sparse = [int(row["id"]) for row in rows
                  if row["id"] is not None and int(row["id"]) not in established_set]
        raw_considered = int(rows[0]["raw_count"]) if rows else 0
        eligible_count = int(rows[0]["eligible_count"]) if rows else 0
        mixed = []
        for index in range(max(len(sparse), len(established))):
            if index < len(sparse): mixed.append(sparse[index])
            if index < len(established): mixed.append(int(established[index]))
        eligible_frontier = [endpoint for endpoint in sorted(frontier)
                             if endpoint in established_set or endpoint in sparse]
        ordered = list(dict.fromkeys([*eligible_frontier, *mixed]))[:size]
        return ordered, {"eligible": eligible_count, "raw_considered": raw_considered,
                         "no_bridge": max(0, raw_considered - eligible_count),
                         "established": len(established_set)}

    def _bootstrap_word_candidates(self, space, count, excluded, cursor):
        if count < 1:
            return [], {"raw_available": 0, "anchor_queries": 0}
        self.db.connection.execute(
            "CREATE TEMP TABLE IF NOT EXISTS active_sweep_background_ids "
            "(id INTEGER PRIMARY KEY) WITHOUT ROWID")
        self.db.connection.execute("DELETE FROM active_sweep_background_ids")
        self.db.connection.executemany(
            "INSERT INTO active_sweep_background_ids(id) VALUES (?)",
            ((int(query),) for query in space.model.queries))
        self.db.connection.execute(
            "CREATE TEMP TABLE IF NOT EXISTS active_sweep_raw_words "
            "(id INTEGER PRIMARY KEY, support INTEGER NOT NULL) WITHOUT ROWID")
        self.db.connection.execute("DELETE FROM active_sweep_raw_words")
        self.db.connection.execute(
            """INSERT INTO active_sweep_raw_words(id,support)
               WITH word_support AS (
                   SELECT word_id id,COUNT(*) support FROM observations
                   WHERE judgment IN (0,1) GROUP BY word_id
               )
               SELECT words.id,COALESCE(support.support,0)
               FROM words LEFT JOIN word_support support ON support.id=words.id
               WHERE COALESCE(support.support,0)<?
                 AND NOT EXISTS (
                     SELECT 1 FROM observations observation
                     JOIN active_sweep_background_ids background
                       ON background.id=observation.query_id
                     WHERE observation.word_id=words.id
                       AND observation.judgment IN (0,1))""",
            (space.min_word_observations,))
        raw_available = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM active_sweep_raw_words").fetchone()[0])
        raw_rows = self.db.connection.execute(
            "SELECT id,support FROM active_sweep_raw_words WHERE id>? ORDER BY id LIMIT ?",
            (cursor, count)).fetchall()

        query_counts: dict[int, list[int]] = {}
        for _word, query, judgment in getattr(space, "cells", ()):
            counts = query_counts.setdefault(int(query), [0, 0])
            counts[0] += 1
            counts[1] += int(judgment == 1)
        anchors = []
        for query, (support, valid) in query_counts.items():
            if support < space.min_query_observations:
                continue
            probability = valid / support
            anchors.append((abs(probability - .5), -support, query, probability))
        anchors.sort()
        anchor_support = self._supports("query", [item[2] for item in anchors[:max(count, 1)]])
        candidates = []
        reserved = set(excluded)
        for index, row in enumerate(raw_rows):
            word = int(row["id"])
            rotated_anchors = anchors[index % len(anchors):] + anchors[:index % len(anchors)] if anchors else []
            chosen = next((anchor for anchor in rotated_anchors
                           if (word, anchor[2]) not in reserved
                           and self.db.observation(anchor[2], word) is None), None)
            if chosen is None:
                continue
            _distance, _negative_support, query, probability = chosen
            candidates.append(SweepCandidate(
                word, query, "active", "word-bootstrap", None, "word",
                None, probability * (1 - probability), int(row["support"]),
                anchor_support.get(query, 0)))
            reserved.add((word, query))
        return candidates, {"raw_available": raw_available,
                            "anchor_queries": len(anchors)}

    def _query_endpoint_pool(self, size, frontier, established, background_words, threshold,
                             usable_words, excluded, cursor, refresh_eligible=True):
        """Advance through eligible queries, retaining only those with an unknown usable edge."""
        self.db.connection.execute(
            "CREATE TEMP TABLE IF NOT EXISTS active_sweep_background_ids "
            "(id INTEGER PRIMARY KEY) WITHOUT ROWID")
        self.db.connection.execute("DELETE FROM active_sweep_background_ids")
        self.db.connection.executemany(
            "INSERT INTO active_sweep_background_ids(id) VALUES (?)",
            ((int(endpoint),) for endpoint in background_words))
        self.db.connection.execute(
            "CREATE TEMP TABLE IF NOT EXISTS active_sweep_eligible_queries "
            "(id INTEGER PRIMARY KEY, support INTEGER NOT NULL) WITHOUT ROWID")
        if refresh_eligible:
            self.db.connection.execute("DELETE FROM active_sweep_eligible_queries")
            self.db.connection.execute(
                """INSERT INTO active_sweep_eligible_queries(id,support)
               WITH query_support AS (
                   SELECT query_id id,COUNT(*) support FROM observations
                   WHERE judgment IN (0,1) GROUP BY query_id HAVING COUNT(*)<?
               ), bridged AS (
                   SELECT DISTINCT o.query_id id
                   FROM active_sweep_background_ids background
                   JOIN observations o ON o.word_id=background.id
                   WHERE o.judgment IN (0,1)
               )
               SELECT support.id,support.support FROM query_support support
               JOIN bridged ON bridged.id=support.id""", (threshold,))
        eligible_count = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM active_sweep_eligible_queries").fetchone()[0])
        frontier_set = set(frontier)
        sparse, windows_examined, exhausted_skipped = [], 0, 0
        page_size = size
        current = cursor
        population_exhausted = False
        while len(sparse) < size:
            if current is None:
                rows = self.db.connection.execute(
                    "SELECT id,support FROM active_sweep_eligible_queries "
                    "ORDER BY support,id LIMIT ?", (page_size,)).fetchall()
            else:
                rows = self.db.connection.execute(
                    """SELECT id,support FROM active_sweep_eligible_queries
                       WHERE support>? OR (support=? AND id>?)
                       ORDER BY support,id LIMIT ?""",
                    (current[0], current[0], current[1], page_size)).fetchall()
            if not rows:
                population_exhausted = True
                break
            windows_examined += 1
            current = (int(rows[-1]["support"]), int(rows[-1]["id"]))
            candidate_ids = [int(row["id"]) for row in rows]
            pairable = self._pairable_queries(candidate_ids, usable_words, excluded)
            exhausted_skipped += len(candidate_ids) - len(pairable)
            sparse.extend(sorted(pairable, key=lambda endpoint: (
                endpoint not in frontier_set, candidate_ids.index(endpoint))))
            if len(rows) < page_size:
                population_exhausted = True
                break
        sparse = list(dict.fromkeys(sparse))[:size]
        established_candidates = [int(endpoint) for endpoint in established[:size]]
        pairable_established = self._pairable_queries(
            established_candidates, usable_words, excluded)
        mixed = []
        for index in range(max(len(sparse), len(pairable_established))):
            if index < len(sparse):
                mixed.append(sparse[index])
            if index < len(pairable_established):
                mixed.append(pairable_established[index])
        eligible_frontier = [endpoint for endpoint in sorted(frontier)
                             if endpoint in sparse or endpoint in pairable_established]
        ordered = list(dict.fromkeys([*eligible_frontier, *mixed]))[:size]
        return ordered, {
            "eligible": eligible_count, "raw_considered": eligible_count, "no_bridge": 0,
            "established": len(established), "windows_examined": windows_examined,
            "exhausted_skipped": exhausted_skipped,
            "pairable_collected": len(ordered),
            "population_exhausted": population_exhausted,
        }, current

    def _pairable_queries(self, query_ids, word_ids, excluded):
        if not query_ids or not word_ids:
            return []
        query_marks = ",".join("?" for _ in query_ids)
        word_marks = ",".join("?" for _ in word_ids)
        observed = {(int(row[0]), int(row[1])) for row in self.db.connection.execute(
            f"SELECT query_id,word_id FROM observations WHERE query_id IN ({query_marks}) "
            f"AND word_id IN ({word_marks})", (*query_ids, *word_ids))}
        reserved = {(query, word) for word, query in excluded}
        unavailable = observed | reserved
        return [query for query in query_ids
                if any((query, word) not in unavailable for word in word_ids)]

    def _supports(self, axis, ids):
        if not ids: return {}
        column = "word_id" if axis == "word" else "query_id"
        placeholders = ",".join("?" for _ in ids)
        return {int(row["id"]): int(row["support"]) for row in self.db.connection.execute(
            f"SELECT {column} id,COUNT(*) support FROM observations WHERE judgment IN (0,1) AND {column} IN ({placeholders}) GROUP BY {column}", ids)}

    def _random_candidate(self, rng, excluded, origin="fallback-explore", fallback_reason=None):
        max_word = int(self.db.connection.execute("SELECT COALESCE(MAX(id),0) FROM words").fetchone()[0])
        max_query = int(self.db.connection.execute("SELECT COALESCE(MAX(id),0) FROM queries").fetchone()[0])
        for _ in range(500):
            word_row = self.db.connection.execute("SELECT id FROM words WHERE id>=? ORDER BY id LIMIT 1",
                                                  (rng.randint(1, max_word),)).fetchone()
            query_row = self.db.connection.execute("SELECT id FROM queries WHERE id>=? ORDER BY id LIMIT 1",
                                                   (rng.randint(1, max_query),)).fetchone()
            if word_row is None or query_row is None: continue
            word, query = int(word_row[0]), int(query_row[0])
            if (word, query) in excluded or self.db.observation(query, word) is not None: continue
            ws = int(self.db.connection.execute("SELECT COUNT(*) FROM observations WHERE word_id=? AND judgment IN (0,1)", (word,)).fetchone()[0])
            qs = int(self.db.connection.execute("SELECT COUNT(*) FROM observations WHERE query_id=? AND judgment IN (0,1)", (query,)).fetchone()[0])
            return SweepCandidate(word, query, "explore", origin, fallback_reason,
                                  "random", None, None, ws, qs)
        return None

    def _persist_plan(self, run_id, batch, candidates):
        ordinal = int(self.db.connection.execute(
            "SELECT COALESCE(MAX(ordinal),0) FROM active_sweep_pairs WHERE run_id=?", (run_id,)).fetchone()[0])
        with self.db.transaction():
            self.db.connection.executemany(
                """INSERT INTO active_sweep_pairs(run_id,ordinal,batch,word_id,query_id,mode,selection_origin,
                   fallback_reason,centered_axis,predicted_probability,acquisition_score,
                   word_support_before,query_support_before)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                ((run_id, ordinal + index, batch, item.word_id, item.query_id, item.mode,
                  item.selection_origin, item.fallback_reason, item.centered_axis,
                  item.probability, item.score,
                  item.word_support, item.query_support)
                 for index, item in enumerate(candidates, 1)))

    def _pending(self, run_id):
        return list(self.db.connection.execute(
            "SELECT * FROM active_sweep_pairs WHERE run_id=? AND status='planned' ORDER BY ordinal", (run_id,)))

    def _frontier(self, run_id):
        rows = self.db.connection.execute(
            "SELECT word_id,query_id FROM active_sweep_pairs WHERE run_id=? AND judgment=1 ORDER BY ordinal DESC LIMIT 100",
            (run_id,)).fetchall()
        return {int(row["word_id"]) for row in rows}, {int(row["query_id"]) for row in rows}

    def _counts(self, run_id):
        row = self.db.connection.execute(
            """SELECT COUNT(*) complete,SUM(judgment=1) valid,SUM(judgment=0) invalid,SUM(judgment=2) uncertain,
                      SUM(mode='active') active,SUM(mode='explore') explore,
                      SUM(selection_origin='planned-explore') planned_explore,
                      SUM(selection_origin='fallback-explore') fallback_explore,
                      SUM(selection_origin='word-bootstrap') word_bootstrap,
                      SUM(selection_origin='word-development') word_development,
                      SUM(selection_origin='query-active') query_active,
                      COUNT(DISTINCT word_id) words,COUNT(DISTINCT query_id) queries
               FROM active_sweep_pairs WHERE run_id=? AND status='complete'""", (run_id,)).fetchone()
        return {key: int(row[key] or 0) for key in row.keys()}

    def _report(self, run_id, config, counts, refits, total_refits, invocation_judgments, elapsed,
                space=None):
        rows = list(self.db.connection.execute(
            "SELECT * FROM active_sweep_pairs WHERE run_id=? AND status='complete'", (run_id,)))
        probabilities = [float(row["predicted_probability"]) for row in rows if row["predicted_probability"] is not None]
        fallback_reasons = Counter(str(row["fallback_reason"]) for row in rows
                                   if row["fallback_reason"] is not None)
        by_mode = {}
        for mode in ("active", "explore"):
            group = [row for row in rows if row["mode"] == mode]
            by_mode[mode] = {"judgments": len(group), "valid": sum(row["judgment"] == 1 for row in group),
                             "valid_rate": sum(row["judgment"] == 1 for row in group) / len(group) if group else None}
        touched_words = sorted({int(row["word_id"]) for row in rows})
        touched_queries = sorted({int(row["query_id"]) for row in rows})
        bootstrap_rows = [row for row in rows if row["selection_origin"] == "word-bootstrap"]
        development_rows = [row for row in rows if row["selection_origin"] == "word-development"]
        query_active_rows = [row for row in rows if row["selection_origin"] == "query-active"]
        bootstrap_words = {int(row["word_id"]) for row in bootstrap_rows}
        bridged_bootstrap_words = {int(row["word_id"]) for row in bootstrap_rows
                                   if int(row["judgment"]) in (0, 1)}
        word_frontier = None
        if space is not None:
            established_lifecycle = self._established_word_lifecycle(space, config)
            cohort_target = int(config.get("word_frontier_target", 48))
            cohort_pool, word_diagnostics = self._endpoint_pool(
                "word", max(2, cohort_target * 2), set(), space.model.words, space.model.queries,
                space.min_word_observations)
            _raw, raw_diagnostics = self._bootstrap_word_candidates(
                space, 1, set(), self._word_bootstrap_cursor)
            adaptable_ids = [word for word in cohort_pool if word not in set(space.model.words)]
            adaptable_support = list(self._supports("word", adaptable_ids).values())
            developed_words = {int(row["word_id"]) for row in development_rows}
            def valid_rate(group):
                return (sum(row["judgment"] == 1 for row in group) / len(group)
                        if group else None)
            word_frontier = {
                "aggressive_enabled": bool(config.get("aggressive_word_frontier", False)),
                "target_sparse_word_cohort": cohort_target,
                "established_words": len(space.model.words),
                **established_lifecycle,
                "adaptable_sparse_words": word_diagnostics["eligible"],
                "raw_unadapted_candidate_words": raw_diagnostics["raw_available"],
                "established_queries": len(space.model.queries),
                "adaptable_sparse_queries": (self._last_pool_diagnostics.get("eligible_queries")),
                "raw_words_selected_for_bootstrap": len(bootstrap_words),
                "word_bootstrap_judgments": len(bootstrap_rows),
                "word_development_judgments": len(development_rows),
                "query_side_active_judgments": len(query_active_rows),
                "new_bridged_sparse_words": len(bridged_bootstrap_words),
                "new_adaptable_sparse_words": len(bridged_bootstrap_words),
                "word_centered_active_judgments": sum(
                    row["mode"] == "active" and row["centered_axis"] == "word" for row in rows),
                "sparse_words_support_at_least_10": sum(value >= 10 for value in adaptable_support),
                "sparse_words_support_at_least_20": sum(value >= 20 for value in adaptable_support),
                "sparse_words_support_at_least_30": sum(value >= 30 for value in adaptable_support),
                "sparse_words_support_at_least_40": sum(value >= 40 for value in adaptable_support),
                "adaptable_support": ({"min": min(adaptable_support),
                    "median": statistics.median(adaptable_support),
                    "mean": statistics.mean(adaptable_support), "max": max(adaptable_support)}
                    if adaptable_support else None),
                "sparse_words_promoted": established_lifecycle["promotions_during_run"],
                "established_word_history": config.get("established_word_history", []),
                "active_valid_rate": valid_rate([row for row in rows if row["mode"] == "active"]),
                "bootstrap_valid_rate": valid_rate(bootstrap_rows),
                "word_development_valid_rate": valid_rate(development_rows),
                "query_side_active_valid_rate": valid_rate(query_active_rows),
            }
        def support_summary(axis, ids):
            values = list(self._supports(axis, ids).values())
            return ({"min": min(values), "median": statistics.median(values),
                     "mean": statistics.mean(values), "max": max(values)} if values else None)
        return {"report_format_version": 1, "run_id": run_id, "configuration": config,
                "total_new_judgments": counts["complete"], "valid": counts["valid"],
                "invalid": counts["invalid"], "uncertain": counts["uncertain"],
                "unique_words_touched": counts["words"], "unique_queries_touched": counts["queries"],
                "active_selections": counts["active"], "exploratory_selections": counts["explore"],
                "planned_active": counts["active"] + counts["fallback_explore"],
                "actual_active": counts["active"],
                "planned_exploration": counts["planned_explore"],
                "fallback_exploration": counts["fallback_explore"],
                "fallback_reasons": dict(fallback_reasons),
                "word_frontier": word_frontier,
                "latest_pool_diagnostics": (self._last_pool_diagnostics
                                             or config.get("latest_pool_diagnostics")),
                "judgment_log": {"storage": "sqlite", "table": "active_sweep_judgments",
                                 "records": int(self.db.connection.execute(
                                     "SELECT COUNT(*) FROM active_sweep_judgments WHERE run_id=?",
                                     (run_id,)).fetchone()[0]),
                                 "order_by": ["run_id", "judgment_index"]},
                "model_refits": total_refits, "model_refits_this_invocation": refits,
                "judgments_this_invocation": invocation_judgments, "elapsed_seconds": elapsed,
                "judgments_per_second": invocation_judgments / elapsed if elapsed else None,
                "selection_modes": by_mode,
                "selected_probability": ({"count": len(probabilities), "min": min(probabilities),
                    "mean": statistics.mean(probabilities), "median": statistics.median(probabilities),
                    "max": max(probabilities)} if probabilities else None),
                "word_support": support_summary("word", touched_words),
                "query_support": support_summary("query", touched_queries),
                "new_word_endpoints": len({int(row["word_id"]) for row in rows
                                           if int(row["word_support_before"]) == 0}),
                "new_query_endpoints": len({int(row["query_id"]) for row in rows
                                            if int(row["query_support_before"]) == 0})}

    @staticmethod
    def _render(payload):
        return "ACTIVE SWEEP {run_id}\n{body}\n".format(
            run_id=payload["run_id"], body="\n".join(
                f"{key}: {value}" for key, value in payload.items()
                if key not in {"run_id", "report_format_version"}))
