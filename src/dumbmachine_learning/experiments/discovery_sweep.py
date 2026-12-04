from __future__ import annotations
from forbantearny.config import resource_path

import json
import random
import statistics
import time
from dataclasses import replace
from dataclasses import dataclass
from pathlib import Path

from tqdm import tqdm

from ..db.database import Database
from ..learning.game import LearningGame
from ..models import Judgment
from ..oracle.base import GrammarOracle
from ..oracle.execution import OracleWorkItem, OracleWorkResult, execute_bounded
from ..queries.generation import query_text


def sample_seed_queries(db: Database, count: int, seed: int) -> list[int]:
    """Reproducibly sample distinct queries and provenance sentences without a table shuffle."""
    if count < 1:
        raise ValueError("query count must be positive")
    maximum = int(db.connection.execute("SELECT COALESCE(MAX(id),0) FROM queries").fetchone()[0])
    available = int(db.connection.execute("SELECT COUNT(DISTINCT sentence_id) FROM queries").fetchone()[0])
    if count > available:
        raise ValueError(f"requested {count} queries but only {available} distinct provenance sentences exist")
    rng = random.Random(seed)
    chosen: list[int] = []
    sentences: set[int] = set()
    templates: set[str] = set()
    attempts = 0
    while len(chosen) < count:
        attempts += 1
        if attempts > max(1000, count * 100):
            raise LookupError("could not find enough distinct seed queries")
        pivot = rng.randint(1, maximum)
        row = db.connection.execute(
            "SELECT id,sentence_id FROM queries WHERE id>=? ORDER BY id LIMIT 1", (pivot,)
        ).fetchone()
        if row is None:
            row = db.connection.execute("SELECT id,sentence_id FROM queries ORDER BY id LIMIT 1").fetchone()
        assert row is not None
        query_id, sentence_id = int(row[0]), int(row[1])
        if query_id in chosen or sentence_id in sentences:
            continue
        template = query_text(db, query_id)
        if template in templates:
            continue
        chosen.append(query_id)
        sentences.add(sentence_id)
        templates.add(template)
    return chosen


@dataclass(frozen=True)
class SweepResult:
    run_id: int
    report_path: Path
    json_path: Path
    queries_completed: int
    oracle_calls: int
    cache_hits: int
    elapsed_seconds: float


class DiscoverySweep:
    def __init__(self, db: Database, oracle: GrammarOracle) -> None:
        self.db = db
        self.oracle = oracle

    def create(self, query_count: int, steps_per_query: int, seed: int,
               output: Path | None = None, profile: bool = False) -> int:
        query_ids = sample_seed_queries(self.db, query_count, seed)
        with self.db.transaction():
            cur = self.db.connection.execute(
                """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,oracle_version,config_json,report_path)
                   VALUES ('discovery-sweep',?,?,?,?,?,?,?)""",
                (seed, query_count, steps_per_query, self.oracle.name, self.oracle.version,
                 json.dumps({"profile": profile}, sort_keys=True), str(output) if output else None),
            )
            run_id = int(cur.lastrowid)
            self.db.connection.executemany(
                """INSERT INTO experiment_run_queries(run_id,ordinal,query_id,planned_steps)
                   VALUES (?,?,?,?)""",
                ((run_id, index, query_id, steps_per_query) for index, query_id in enumerate(query_ids, 1)),
            )
        return run_id

    def run(self, run_id: int, *, output: Path | None = None,
            progress: bool = True, verbose: bool = False, workers: int = 1) -> SweepResult:
        run = self.db.connection.execute("SELECT * FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        if run is None:
            raise KeyError(f"unknown experiment run {run_id}")
        if run["kind"] != "discovery-sweep":
            raise ValueError(f"experiment {run_id} is not a discovery sweep")
        config = json.loads(run["config_json"])
        config["workers"] = workers
        self.db.connection.execute(
            "UPDATE experiment_runs SET status='active',updated_at=CURRENT_TIMESTAMP,config_json=? WHERE id=?",
            (json.dumps(config, sort_keys=True), run_id),
        )
        self.db.connection.commit()
        return self._run_concurrent(run_id, run, output, progress, verbose, workers)
        started = time.perf_counter()
        rows = self.db.connection.execute(
            "SELECT * FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal", (run_id,)
        ).fetchall()
        query_bar = tqdm(rows, desc="Queries", unit="query", disable=not progress, dynamic_ncols=True)
        try:
            for item in query_bar:
                actual_completed = int(item["completed_steps"])
                if item["game_id"] is not None:
                    actual_completed = int(self.db.game(int(item["game_id"]))["step_count"])
                    self.db.connection.execute(
                        "UPDATE experiment_run_queries SET completed_steps=? WHERE run_id=? AND ordinal=?",
                        (actual_completed, run_id, item["ordinal"]),
                    )
                    self.db.connection.commit()
                if actual_completed >= int(item["planned_steps"]):
                    continue
                game_id = item["game_id"]
                if game_id is None:
                    population_id = self.db.create_population("all-words")
                    game = LearningGame.create(
                        self.db, f"sweep-{run_id}-q{item['ordinal']}", "discovery", self.oracle,
                        population_id, seed=int(run["seed"]) + int(item["ordinal"]),
                        seed_query_id=int(item["query_id"]),
                    )
                    game_id = game.id
                    self.db.connection.execute(
                        "UPDATE experiment_run_queries SET game_id=?,status='active' WHERE run_id=? AND ordinal=?",
                        (game_id, run_id, item["ordinal"]),
                    )
                    self.db.connection.commit()
                else:
                    game = LearningGame(self.db, int(game_id), self.oracle)
                remaining = int(item["planned_steps"]) - actual_completed
                step_bar = tqdm(range(remaining), desc=f"Q{item['query_id']} steps", unit="step",
                                leave=False, disable=not progress, dynamic_ncols=True)
                for _ in step_bar:
                    result = game.step()
                    self.db.connection.execute(
                        """UPDATE experiment_run_queries SET completed_steps=?,status=?
                           WHERE run_id=? AND ordinal=?""",
                        (result.step_number,
                         "complete" if result.step_number >= int(item["planned_steps"]) else "active",
                         run_id, item["ordinal"]),
                    )
                    self.db.connection.commit()
                    if verbose:
                        tqdm.write(f"Q{result.query_id} {result.word}: {result.judgment.name}")
        except BaseException:
            self.db.connection.execute(
                "UPDATE experiment_runs SET status='failed',updated_at=CURRENT_TIMESTAMP WHERE id=?", (run_id,)
            )
            self.db.connection.commit()
            raise
        finally:
            query_bar.close()
        self.db.connection.execute(
            """UPDATE experiment_runs SET status='complete',updated_at=CURRENT_TIMESTAMP,
               completed_at=CURRENT_TIMESTAMP WHERE id=?""", (run_id,)
        )
        self.db.connection.commit()
        elapsed = time.perf_counter() - started
        report_path, json_path, payload = self.write_report(run_id, output, elapsed)
        return SweepResult(run_id, report_path, json_path, payload["summary"]["queries_completed"],
                           payload["summary"]["oracle_calls"], payload["summary"]["cache_hits"], elapsed)

    def _run_concurrent(self, run_id: int, run, output: Path | None,
                        progress: bool, verbose: bool, workers: int) -> SweepResult:
        started = time.perf_counter()
        rows = self.db.connection.execute(
            "SELECT * FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal", (run_id,)
        ).fetchall()
        games: dict[int, tuple[object, LearningGame]] = {}
        for item in rows:
            if item["game_id"] is None:
                population_id = self.db.create_population("all-words")
                game = LearningGame.create(self.db, f"sweep-{run_id}-q{item['ordinal']}", "discovery",
                    self.oracle, population_id, seed=int(run["seed"]) + int(item["ordinal"]),
                    seed_query_id=int(item["query_id"]))
                self.db.connection.execute(
                    "UPDATE experiment_run_queries SET game_id=?,status='active' WHERE run_id=? AND ordinal=?",
                    (game.id, run_id, item["ordinal"]))
                self.db.connection.commit()
            else:
                game = LearningGame(self.db, int(item["game_id"]), self.oracle)
            games[int(item["ordinal"])] = (item, game)
        total_remaining = sum(max(0, int(item["planned_steps"]) - int(game.row["step_count"]))
                              for item, game in games.values())
        bar = tqdm(total=total_remaining, desc="Discovery sweep", unit="step",
                   disable=not progress, dynamic_ncols=True)
        failed = 0
        retry_attempts = 0
        try:
            while True:
                planned = []
                owners = {}
                for ordinal, (item, game) in games.items():
                    if int(game.row["step_count"]) >= int(item["planned_steps"]):
                        continue
                    plan = game.plan_step()
                    if plan.cached_judgment is not None:
                        result = game.complete_planned(plan, plan.cached_judgment, cached=True, oracle_ms=0.0)
                        self._update_discovery_progress(run_id, item, result.step_number)
                        bar.update(1)
                        continue
                    work = OracleWorkItem(None, game.id, plan.proposal.query_id, plan.proposal.word_id,
                                          plan.rendered_sentence, ordinal)
                    planned.append(work)
                    owners[(work.game_id, work.query_id, work.word_id)] = (item, game, plan)
                if not planned:
                    break

                def completed(result: OracleWorkResult, completion_ordinal: int) -> None:
                    nonlocal failed, retry_attempts
                    retry_attempts += result.retry_attempts
                    item, game, plan = owners[(result.work_item.game_id, result.work_item.query_id,
                                               result.work_item.word_id)]
                    if result.error is not None or result.judgment is None:
                        failed += 1
                        return
                    profile = {**plan.profile, "attempts": float(result.attempts),
                               "retry_attempts": float(result.retry_attempts),
                               "completion_ordinal": float(completion_ordinal)}
                    plan = replace(plan, profile=profile)
                    step = game.complete_planned(plan, result.judgment, cached=False,
                                                 oracle_ms=result.oracle_seconds * 1000)
                    self._update_discovery_progress(run_id, item, step.step_number)
                    bar.update(1)
                    if verbose:
                        tqdm.write(f"Q{step.query_id} {step.word}: {step.judgment.name}")

                execute_bounded(planned, self.oracle, min(workers, len(planned)), completed)
                if failed:
                    break
        except BaseException:
            self.db.connection.execute("UPDATE experiment_runs SET status='failed' WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            bar.close()
        status = "failed" if failed else "complete"
        config = json.loads(self.db.connection.execute(
            "SELECT config_json FROM experiment_runs WHERE id=?", (run_id,)).fetchone()[0])
        config.update({"retry_attempts": retry_attempts, "failed_calls": failed})
        self.db.connection.execute(
            """UPDATE experiment_runs SET status=?,config_json=?,updated_at=CURRENT_TIMESTAMP,
               completed_at=CASE WHEN ?='complete' THEN CURRENT_TIMESTAMP ELSE completed_at END WHERE id=?""",
            (status, json.dumps(config, sort_keys=True), status, run_id))
        self.db.connection.commit()
        elapsed = time.perf_counter() - started
        report_path, json_path, payload = self.write_report(run_id, output, elapsed)
        return SweepResult(run_id, report_path, json_path, payload["summary"]["queries_completed"],
                           payload["summary"]["oracle_calls"], payload["summary"]["cache_hits"], elapsed)

    def _update_discovery_progress(self, run_id: int, item, step_number: int) -> None:
        status = "complete" if step_number >= int(item["planned_steps"]) else "active"
        self.db.connection.execute(
            "UPDATE experiment_run_queries SET completed_steps=?,status=? WHERE run_id=? AND ordinal=?",
            (step_number, status, run_id, item["ordinal"]))
        self.db.connection.commit()

    def write_report(self, run_id: int, output: Path | None = None,
                     elapsed_seconds: float | None = None) -> tuple[Path, Path, dict]:
        run = self.db.connection.execute("SELECT * FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        assert run is not None
        if output is None:
            output = (Path(run["report_path"]) if run["report_path"] else
                      (resource_path('data') / 'reports') / f"discovery-sweep-run-{run_id}.txt")
        output.parent.mkdir(parents=True, exist_ok=True)
        items = self._query_results(run_id)
        signatures = self._signatures(run_id)
        similarities = self._similarities(signatures, [item["query_id"] for item in items])
        sampled_fractions = [item["sampled_valid_fraction"] for item in items if item["sampled_valid_fraction"] is not None]
        config = json.loads(run["config_json"])
        sum_oracle_seconds = sum(item["oracle_seconds"] for item in items)
        oracle_calls = sum(item["new_oracle_calls"] for item in items)
        summary = {
            "workers": int(config.get("workers", 1)),
            "planned_pairs": int(run["query_count"]) * int(run["steps_per_query"]),
            "queries_attempted": len(items),
            "queries_completed": sum(item["completed_steps"] >= item["requested_steps"] for item in items),
            "oracle_calls": oracle_calls,
            "cache_hits": sum(item["cache_hits"] for item in items),
            "retry_attempts": int(config.get("retry_attempts", 0)),
            "failed_calls": int(config.get("failed_calls", 0)),
            "wall_clock_seconds": elapsed_seconds,
            "sum_oracle_seconds": sum_oracle_seconds,
            "effective_concurrency": sum_oracle_seconds / elapsed_seconds if elapsed_seconds else 0.0,
            "calls_per_second": oracle_calls / elapsed_seconds if elapsed_seconds else 0.0,
            "mean_valid_fraction": statistics.mean(sampled_fractions) if sampled_fractions else None,
            "median_valid_fraction": statistics.median(sampled_fractions) if sampled_fractions else None,
            "min_valid_fraction": min(sampled_fractions) if sampled_fractions else None,
            "max_valid_fraction": max(sampled_fractions) if sampled_fractions else None,
            "all_invalid": sum(item["partition_class"] == "all-invalid" for item in items),
            "mixed": sum(item["partition_class"] == "mixed" for item in items),
            "all_valid": sum(item["partition_class"] == "all-valid" for item in items),
        }
        payload = {"run": dict(run), "queries": items, "signatures": signatures,
                   "pairwise_similarity": similarities, "summary": summary}
        json_path = output.with_suffix(".json")
        output.write_text(self._render_text(payload), encoding="utf-8")
        json_path.write_text(json.dumps(payload, indent=2, default=str), encoding="utf-8")
        self.db.connection.execute("UPDATE experiment_runs SET report_path=? WHERE id=?", (str(output), run_id))
        self.db.connection.commit()
        return output, json_path, payload

    def _query_results(self, run_id: int) -> list[dict]:
        results = []
        rows = self.db.connection.execute(
            """SELECT rq.*,g.step_count FROM experiment_run_queries rq
               LEFT JOIN learning_games g ON g.id=rq.game_id WHERE rq.run_id=? ORDER BY rq.ordinal""", (run_id,)
        )
        for row in rows:
            query, tokens = self.db.query_tokens(int(row["query_id"]))
            provenance = next(token for token in tokens if token["position"] == query["slot_position"])
            steps = [] if row["game_id"] is None else self.db.connection.execute(
                """SELECT gs.*,w.text word,o.oracle source FROM game_steps gs JOIN words w ON w.id=gs.word_id
                   JOIN observations o ON o.query_id=gs.query_id AND o.word_id=gs.word_id
                   WHERE gs.game_id=? ORDER BY gs.step""", (row["game_id"],)
            ).fetchall()
            grouped = {name: [] for name in ("VALID", "INVALID", "UNCERTAIN")}
            grouped["VALID"].append({"word": provenance["literal"], "source": "provenance"})
            for step in steps:
                grouped[Judgment(step["judgment"]).name].append({"word": step["word"], "source": step["source"]})
            binary = [Judgment(step["judgment"]) for step in steps if int(step["judgment"]) != 2]
            valid = sum(value is Judgment.VALID for value in binary)
            fraction = valid / len(binary) if binary else None
            if not binary:
                partition = "no-binary-results"
            elif valid == 0:
                partition = "all-invalid"
            elif valid == len(binary):
                partition = "all-valid"
            else:
                partition = "mixed"
            profile_totals: dict[str, float] = {}
            for step in steps:
                for key, value in json.loads(step["profile_json"] or "{}").items():
                    if key.endswith("_ms") and isinstance(value, (int, float)):
                        profile_totals[key] = profile_totals.get(key, 0.0) + float(value)
            results.append({"ordinal": int(row["ordinal"]), "query_id": int(row["query_id"]),
                "game_id": row["game_id"], "template": query_text(self.db, int(row["query_id"])),
                "provenance_sentence": query["source_text"], "provenance_word": provenance["literal"],
                "requested_steps": int(row["planned_steps"]), "completed_steps": len(steps),
                "counts": {name.lower(): len(values) for name, values in grouped.items()}, "words": grouped,
                "new_oracle_calls": sum(not bool(step["cached"]) for step in steps),
                "cache_hits": sum(bool(step["cached"]) for step in steps),
                "selection_seconds": sum(float(step["selection_ms"]) for step in steps) / 1000,
                "oracle_seconds": sum(float(step["oracle_ms"]) for step in steps) / 1000,
                "sqlite_seconds": sum(float(step["sqlite_ms"]) for step in steps) / 1000,
                "total_seconds": sum(float(step["selection_ms"] + step["oracle_ms"] + step["sqlite_ms"]) for step in steps) / 1000,
                "selection_profile_ms": profile_totals,
                "sampled_valid_fraction": fraction, "partition_class": partition})
        return results

    def _signatures(self, run_id: int) -> list[dict]:
        rows = self.db.connection.execute(
            """SELECT DISTINCT w.text word,gs.query_id,gs.judgment FROM game_steps gs
               JOIN words w ON w.id=gs.word_id JOIN experiment_run_queries rq ON rq.game_id=gs.game_id
               WHERE rq.run_id=? ORDER BY w.text,gs.query_id""", (run_id,)
        )
        signatures: dict[str, dict[str, str]] = {}
        symbols = {0: "-", 1: "+", 2: "?"}
        for row in rows:
            signatures.setdefault(str(row["word"]), {})[str(row["query_id"])] = symbols[int(row["judgment"])]
        return [{"word": word, "answers": answers} for word, answers in signatures.items()]

    @staticmethod
    def _similarities(signatures: list[dict], query_ids: list[int]) -> list[dict]:
        output = []
        for index, left in enumerate(query_ids):
            for right in query_ids[index + 1:]:
                pairs = [(item["answers"][str(left)], item["answers"][str(right)]) for item in signatures
                         if str(left) in item["answers"] and str(right) in item["answers"]]
                binary = [pair for pair in pairs if "?" not in pair]
                left_valid = {item["word"] for item in signatures if item["answers"].get(str(left)) == "+"}
                right_valid = {item["word"] for item in signatures if item["answers"].get(str(right)) == "+"}
                union = left_valid | right_valid
                output.append({"left_query_id": left, "right_query_id": right, "shared": len(pairs),
                    "binary_shared": len(binary),
                    "agreement_rate": sum(a == b for a, b in binary) / len(binary) if binary else None,
                    "valid_jaccard": len(left_valid & right_valid) / len(union) if union else None})
        return output

    @staticmethod
    def _render_text(payload: dict) -> str:
        run, summary = payload["run"], payload["summary"]
        lines = ["DISCOVERY SWEEP", "", "CONFIGURATION", f"run: {run['id']}",
                 f"queries: {run['query_count']}", f"steps/query: {run['steps_per_query']}",
                 f"seed: {run['seed']}", f"oracle: {run['oracle']}", f"created: {run['created_at']}"]
        for item in payload["queries"]:
            lines += ["", "=" * 60, f"QUERY {item['ordinal']} — Q{item['query_id']}", "=" * 60,
                      "", "Template:", item["template"], "", "Provenance:", item["provenance_sentence"],
                      "", "RESULTS", *(f"{name.upper()}: {value}" for name, value in item["counts"].items())]
            for judgment in ("VALID", "INVALID", "UNCERTAIN"):
                lines += ["", f"{judgment} WORDS"]
                lines += [f"{entry['word']} [{entry['source']}]" for entry in item["words"][judgment]] or ["(none)"]
            lines += ["", "TIMING", f"selection: {item['selection_seconds']:.3f}s",
                      f"oracle: {item['oracle_seconds']:.3f}s", f"SQLite: {item['sqlite_seconds']:.3f}s",
                      f"total: {item['total_seconds']:.3f}s"]
            if json.loads(run["config_json"]).get("profile"):
                lines += [f"{key}: {value:.2f}ms" for key, value in item["selection_profile_ms"].items()]
        lines += ["", "=" * 60, "SPARSE CROSS-QUERY SIGNATURES", "=" * 60]
        for item in payload["signatures"]:
            lines.append(item["word"] + "  " + "  ".join(f"Q{q}:{v}" for q, v in item["answers"].items()))
        lines += ["", "PAIRWISE QUERY OVERLAP"]
        for item in payload["pairwise_similarity"]:
            agreement = "n/a" if item["agreement_rate"] is None else f"{item['agreement_rate']:.3f}"
            lines.append(f"Q{item['left_query_id']} / Q{item['right_query_id']}: shared={item['shared']}, agreement={agreement}")
        lines += ["", "=" * 60, "SUMMARY", "=" * 60]
        lines += [f"{key}: {value}" for key, value in summary.items()]
        return "\n".join(lines) + "\n"
