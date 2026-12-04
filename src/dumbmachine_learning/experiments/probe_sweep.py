from __future__ import annotations
from forbantearny.config import resource_path

import json
import math
import time
from dataclasses import dataclass
from pathlib import Path

from tqdm import tqdm

from ..acquisition import (BalancedProbeWordSelector, ObservedAnchorSelector,
                           SelectedEndpoint, exploratory_queries)
from ..db.database import Database
from ..models import Judgment
from ..oracle.base import GrammarOracle
from ..oracle.execution import OracleWorkItem, OracleWorkResult, execute_bounded
from ..queries.generation import query_text, substitute


@dataclass(frozen=True)
class ProbeSweepResult:
    run_id: int
    report_path: Path
    json_path: Path
    words_completed: int
    oracle_calls: int
    cache_hits: int
    elapsed_seconds: float


class ProbeSweep:
    def __init__(self, db: Database, oracle: GrammarOracle,
                 selector: BalancedProbeWordSelector | None = None,
                 anchor_selector: ObservedAnchorSelector | None = None) -> None:
        self.db, self.oracle = db, oracle
        self.selector = selector or BalancedProbeWordSelector()
        self.anchor_selector = anchor_selector or ObservedAnchorSelector()

    def create(self, word_count: int, queries_per_word: int, seed: int,
               output: Path | None = None, anchor_words: int = 0, anchor_queries: int = 0,
               anchor_min_word_support: int = 20, anchor_min_query_support: int = 20) -> int:
        requested_anchor_words = min(anchor_words, word_count)
        requested_anchor_queries = min(anchor_queries, queries_per_word)
        selected_anchor_queries = self.anchor_selector.select_queries(
            self.db, requested_anchor_queries, anchor_min_query_support, seed)
        exploratory_query_ids = exploratory_queries(
            self.db, queries_per_word - len(selected_anchor_queries), seed,
            {item.id for item in selected_anchor_queries})
        selected_queries = selected_anchor_queries + [self._endpoint(query_id, "query", "exploratory")
                                                       for query_id in exploratory_query_ids]
        query_ids = [item.id for item in selected_queries]
        selected_anchor_words = self.anchor_selector.select_words(
            self.db, requested_anchor_words, anchor_min_word_support, seed)
        raw_proposals = self.selector.select(
            self.db, query_ids, word_count + len(selected_anchor_words), seed)
        anchor_word_ids = {item.id for item in selected_anchor_words}
        exploratory_proposals = [item for item in raw_proposals if item.word_id not in anchor_word_ids]
        needed_exploratory = word_count - len(selected_anchor_words)
        if len(exploratory_proposals) < needed_exploratory:
            raise LookupError("not enough disjoint exploratory words")
        exploratory_words = []
        for proposal in exploratory_proposals[:needed_exploratory]:
            stats = self._endpoint(proposal.word_id, "word", "exploratory")
            exploratory_words.append(SelectedEndpoint(stats.id, stats.role, stats.binary_degree,
                stats.valid_count, stats.invalid_count, stats.entropy, proposal.exploration_value,
                proposal.reason))
        selected_words = selected_anchor_words + exploratory_words
        with self.db.transaction():
            cur = self.db.connection.execute(
                """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,oracle_version,config_json,report_path)
                   VALUES ('probe-sweep',?,?,?,?,?,?,?)""",
                (seed, len(query_ids), queries_per_word, self.oracle.name, self.oracle.version,
                 json.dumps({"word_count": word_count, "selector": self.selector.name,
                   "anchor_selector": self.anchor_selector.name, "anchor_words_requested": requested_anchor_words,
                   "anchor_words_selected": len(selected_anchor_words),
                   "anchor_queries_requested": requested_anchor_queries,
                   "anchor_queries_selected": len(selected_anchor_queries),
                   "anchor_min_word_support": anchor_min_word_support,
                   "anchor_min_query_support": anchor_min_query_support}, sort_keys=True),
                 str(output) if output else None),
            )
            run_id = int(cur.lastrowid)
            self.db.connection.executemany(
                """INSERT INTO experiment_run_queries(run_id,ordinal,query_id,planned_steps,status,role,
                   binary_degree,valid_count,invalid_count,entropy,anchor_score)
                   VALUES (?,?,?,?, 'planned',?,?,?,?,?,?)""",
                ((run_id, ordinal, item.id, 0, item.role, item.binary_degree, item.valid_count,
                  item.invalid_count, item.entropy, item.score) for ordinal, item in enumerate(selected_queries, 1)),
            )
            for word_ordinal, word in enumerate(selected_words, 1):
                self.db.connection.execute(
                    """INSERT INTO experiment_run_words(run_id,ordinal,word_id,known_utility,exploration_value,
                       reason,planned_queries,role,binary_degree,valid_count,invalid_count,entropy,anchor_score)
                       VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                    (run_id, word_ordinal, word.id, word.score or 0.0, word.score or 0.0,
                     word.reason, len(selected_queries), word.role, word.binary_degree, word.valid_count,
                     word.invalid_count, word.entropy, word.score),
                )
                pair_rows = []
                for query_ordinal, query in enumerate(selected_queries, 1):
                    quadrant = ("A" if word.role == "anchor" else "E") + ("A" if query.role == "anchor" else "E")
                    known = self.db.observation(query.id, word.id) is not None
                    pair_rows.append((run_id, word_ordinal, query_ordinal, word.id, query.id, quadrant, int(known)))
                self.db.connection.executemany(
                    """INSERT INTO experiment_probe_pairs
                       (run_id,word_ordinal,query_ordinal,word_id,query_id,quadrant,known_before)
                       VALUES (?,?,?,?,?,?,?)""", pair_rows)
        return run_id

    def _endpoint(self, endpoint_id: int, axis: str, role: str) -> SelectedEndpoint:
        column = "word_id" if axis == "word" else "query_id"
        row = self.db.connection.execute(
            f"""SELECT SUM(judgment=1) valid,SUM(judgment=0) invalid,COUNT(*) degree
                 FROM observations WHERE {column}=? AND judgment IN (0,1)""", (endpoint_id,)).fetchone()
        valid, invalid, degree = int(row["valid"] or 0), int(row["invalid"] or 0), int(row["degree"] or 0)
        probability = valid / degree if degree else 0.0
        entropy = 0.0 if probability in (0.0, 1.0) else (
            -probability * math.log2(probability) - (1 - probability) * math.log2(1 - probability))
        return SelectedEndpoint(endpoint_id, role, degree, valid, invalid, entropy, None,
                                "reproducible exploratory selection outside the anchor set")

    def run(self, run_id: int, *, output: Path | None = None,
            progress: bool = True, verbose: bool = False, workers: int = 1) -> ProbeSweepResult:
        run = self.db.connection.execute("SELECT * FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        if run is None or run["kind"] != "probe-sweep":
            raise KeyError(f"unknown probe sweep {run_id}")
        self.db.connection.execute("UPDATE experiment_runs SET status='active',updated_at=CURRENT_TIMESTAMP WHERE id=?", (run_id,))
        config = json.loads(run["config_json"])
        config["workers"] = workers
        self.db.connection.execute("UPDATE experiment_runs SET config_json=? WHERE id=?", (json.dumps(config, sort_keys=True), run_id))
        self.db.connection.commit()
        started = time.perf_counter()
        pairs = self.db.connection.execute(
            """SELECT p.*,w.text,rw.known_utility FROM experiment_probe_pairs p
               JOIN words w ON w.id=p.word_id JOIN experiment_run_words rw
                 ON rw.run_id=p.run_id AND rw.word_id=p.word_id
               WHERE p.run_id=? AND p.status<>'complete'
               ORDER BY p.word_ordinal,p.query_ordinal""", (run_id,),
        ).fetchall()
        pair_bar = tqdm(total=len(pairs), desc="Probe sweep", unit="pair", disable=not progress, dynamic_ncols=True)
        stats = {"cache_hits": 0, "retries": 0, "failed": 0}
        scheduled: set[tuple[int, int]] = set()

        def work_items():
            for planned_ordinal, pair in enumerate(pairs, 1):
                query_id, word_id = int(pair["query_id"]), int(pair["word_id"])
                key = (query_id, word_id)
                if key in scheduled:
                    continue
                scheduled.add(key)
                sentence = substitute(self.db, query_id, str(pair["text"]))
                cached = self.db.observation(query_id, word_id)
                if cached is not None:
                    stats["cache_hits"] += 1
                    result = OracleWorkResult(
                        OracleWorkItem(None, None, query_id, word_id, sentence, planned_ordinal),
                        cached, 0.0, 0, 0,
                    )
                    self._persist_result(run_id, pair, result, planned_ordinal, True)
                    pair_bar.update(1)
                    continue
                yield OracleWorkItem(None, None, query_id, word_id, sentence, planned_ordinal)

        pair_by_key = {(int(pair["query_id"]), int(pair["word_id"])): pair for pair in pairs}

        def completed(result: OracleWorkResult, completion_ordinal: int) -> None:
            pair = pair_by_key[(result.work_item.query_id, result.work_item.word_id)]
            stats["retries"] += result.retry_attempts
            stats["failed"] += result.error is not None
            self._persist_result(run_id, pair, result, completion_ordinal, False)
            pair_bar.update(1)
            pair_bar.set_postfix(in_flight=workers, cache_hits=stats["cache_hits"],
                                 retries=stats["retries"], failed=stats["failed"], refresh=False)
            if verbose:
                label = result.judgment.name if result.judgment is not None else f"FAILED {result.error}"
                tqdm.write(f"{pair['text']} × Q{pair['query_id']}: {label}")
        try:
            execute_bounded(work_items(), self.oracle, workers, completed)
        except BaseException:
            self.db.connection.execute("UPDATE experiment_runs SET status='failed',updated_at=CURRENT_TIMESTAMP WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            pair_bar.close()
        final_status = "failed" if stats["failed"] else "complete"
        self.db.connection.execute(
            """UPDATE experiment_runs SET status=?,updated_at=CURRENT_TIMESTAMP,
               completed_at=CASE WHEN ?='complete' THEN CURRENT_TIMESTAMP ELSE completed_at END WHERE id=?""",
            (final_status, final_status, run_id),
        )
        self.db.connection.commit()
        elapsed = time.perf_counter() - started
        report, json_path, payload = self.write_report(run_id, output, elapsed)
        return ProbeSweepResult(run_id, report, json_path, payload["summary"]["words_completed"],
                                payload["summary"]["oracle_calls"], payload["summary"]["cache_hits"], elapsed)

    def _persist_result(self, run_id: int, pair, result: OracleWorkResult,
                        completion_ordinal: int, cached: bool) -> None:
        query_id, word_id = int(pair["query_id"]), int(pair["word_id"])
        if result.error is not None or result.judgment is None:
            self.db.connection.execute(
                """UPDATE experiment_probe_pairs SET status='failed',completion_ordinal=?,completed_at=CURRENT_TIMESTAMP,
                   attempts=?,retry_attempts=?,error=? WHERE run_id=? AND word_id=? AND query_id=?""",
                (completion_ordinal, result.attempts, result.retry_attempts, result.error,
                 run_id, word_id, query_id),
            )
            self.db.connection.commit()
            return
        if not cached:
            self.db.store_observation(query_id, word_id, result.judgment, self.oracle.name, self.oracle.version)
        with self.db.transaction():
            cur = self.db.connection.execute(
                """INSERT INTO experiments(query_id,word_id,reason,policy,utility,input_sentence,
                   judgment,cached,metadata_json) VALUES (?,?,?,?,?,?,?,?,?)""",
                (query_id, word_id, "word_probe", self.selector.name, pair["known_utility"],
                 result.work_item.rendered_sentence, int(result.judgment), int(cached),
                 json.dumps({"run_id": run_id, "word_ordinal": pair["word_ordinal"],
                    "query_ordinal": pair["query_ordinal"], "oracle_ms": result.oracle_seconds * 1000,
                    "attempts": result.attempts, "retry_attempts": result.retry_attempts}, sort_keys=True)),
            )
            self.db.connection.execute(
                """UPDATE experiment_probe_pairs SET status='complete',experiment_id=?,completion_ordinal=?,
                   completed_at=CURRENT_TIMESTAMP,attempts=?,retry_attempts=?,error=NULL
                   WHERE run_id=? AND word_id=? AND query_id=?""",
                (int(cur.lastrowid), completion_ordinal, result.attempts, result.retry_attempts,
                 run_id, word_id, query_id),
            )
            completed = int(self.db.connection.execute(
                "SELECT COUNT(*) FROM experiment_probe_pairs WHERE run_id=? AND word_id=? AND status='complete'",
                (run_id, word_id),
            ).fetchone()[0])
            planned = int(self.db.connection.execute(
                "SELECT planned_queries FROM experiment_run_words WHERE run_id=? AND word_id=?", (run_id, word_id)
            ).fetchone()[0])
            self.db.connection.execute(
                """UPDATE experiment_run_words SET completed_queries=?,status=? WHERE run_id=? AND word_id=?""",
                (completed, "complete" if completed >= planned else "active", run_id, word_id),
            )

    def write_report(self, run_id: int, output: Path | None = None,
                     elapsed_seconds: float | None = None) -> tuple[Path, Path, dict]:
        run = self.db.connection.execute("SELECT * FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        assert run is not None
        if output is None:
            output = (Path(run["report_path"]) if run["report_path"] else
                      (resource_path('data') / 'reports') / f"probe-sweep-run-{run_id}.txt")
        output.parent.mkdir(parents=True, exist_ok=True)
        query_rows = self.db.connection.execute(
            """SELECT * FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal""", (run_id,)).fetchall()
        query_ids = [int(row["query_id"]) for row in query_rows]
        selected_queries = [{"query_id": int(row["query_id"]), "role": row["role"],
            "binary_degree": int(row["binary_degree"]), "valid_count": int(row["valid_count"]),
            "invalid_count": int(row["invalid_count"]), "entropy": float(row["entropy"]),
            "anchor_score": row["anchor_score"], "template": query_text(self.db, int(row["query_id"]))}
            for row in query_rows]
        words = []
        rows = self.db.connection.execute(
            """SELECT rw.*,w.text FROM experiment_run_words rw JOIN words w ON w.id=rw.word_id
               WHERE rw.run_id=? ORDER BY rw.ordinal""", (run_id,)
        ).fetchall()
        for row in rows:
            observations = self.db.connection.execute(
                """SELECT p.query_id,o.judgment,o.oracle,e.cached,e.metadata_json FROM experiment_probe_pairs p
                   JOIN observations o ON o.query_id=p.query_id AND o.word_id=p.word_id
                   LEFT JOIN experiments e ON e.id=p.experiment_id
                   WHERE p.run_id=? AND p.word_id=? AND p.status='complete' ORDER BY p.query_ordinal""",
                (run_id, row["word_id"]),
            ).fetchall()
            groups = {name: [] for name in ("VALID", "INVALID", "UNCERTAIN")}
            for observation in observations:
                groups[Judgment(observation["judgment"]).name].append({
                    "query_id": int(observation["query_id"]), "template": query_text(self.db, int(observation["query_id"])),
                    "source": observation["oracle"],
                })
            oracle_seconds = sum(
                float(json.loads(observation["metadata_json"] or "{}").get("oracle_ms", 0.0))
                for observation in observations
            ) / 1000
            words.append({"word_id": int(row["word_id"]), "word": row["text"],
                "role": row["role"], "binary_degree": int(row["binary_degree"]),
                "valid_count": int(row["valid_count"]), "invalid_count": int(row["invalid_count"]),
                "entropy": float(row["entropy"]), "anchor_score": row["anchor_score"],
                "known_partition_utility": float(row["known_utility"]),
                "exploration_value": float(row["exploration_value"]),
                "coverage": len(observations) / len(query_ids) if query_ids else 0.0,
                "reason": row["reason"], "observations": groups,
                "oracle_seconds": oracle_seconds,
                "oracle_calls": sum(not bool(item["cached"]) for item in observations),
                "cache_hits": sum(bool(item["cached"]) for item in observations)})
        signatures = [{"word": word["word"], "answers": {
            str(item["query_id"]): symbol for symbol, name in (("+", "VALID"), ("-", "INVALID"), ("?", "UNCERTAIN"))
            for item in word["observations"][name]}} for word in words]
        pair_metrics = self.db.connection.execute(
            """SELECT COUNT(*) planned,SUM(status='failed') failed,SUM(retry_attempts) retries
               FROM experiment_probe_pairs WHERE run_id=?""", (run_id,)
        ).fetchone()
        sum_oracle_seconds = sum(word["oracle_seconds"] for word in words)
        config = json.loads(run["config_json"])
        workers = int(config.get("workers", 1))
        summary = {"workers": workers, "planned_pairs": int(pair_metrics["planned"] or 0),
            "words_tested": len(words),
            "words_completed": int(self.db.connection.execute(
                "SELECT COUNT(*) FROM experiment_run_words WHERE run_id=? AND status='complete'", (run_id,)).fetchone()[0]),
            "queries_touched": len({int(item["query_id"]) for word in words for group in word["observations"].values() for item in group}),
            "observed_pairs_added": sum(sum(len(group) for group in word["observations"].values()) for word in words),
            "oracle_calls": sum(word["oracle_calls"] for word in words),
            "cache_hits": sum(word["cache_hits"] for word in words),
            "retry_attempts": int(pair_metrics["retries"] or 0), "failed_calls": int(pair_metrics["failed"] or 0),
            "wall_clock_seconds": elapsed_seconds, "sum_oracle_seconds": sum_oracle_seconds,
            "effective_concurrency": (sum_oracle_seconds / elapsed_seconds if elapsed_seconds else 0.0),
            "calls_per_second": (sum(word["oracle_calls"] for word in words) / elapsed_seconds if elapsed_seconds else 0.0)}
        quadrant_rows = self.db.connection.execute(
            """SELECT p.quadrant,COUNT(*) planned,SUM(p.known_before) known_before,
                 SUM(CASE WHEN e.cached=0 THEN 1 ELSE 0 END) oracle_calls,
                 SUM(CASE WHEN o.judgment=1 THEN 1 ELSE 0 END) valid,
                 SUM(CASE WHEN o.judgment=0 THEN 1 ELSE 0 END) invalid,
                 SUM(CASE WHEN o.judgment=2 THEN 1 ELSE 0 END) uncertain
               FROM experiment_probe_pairs p LEFT JOIN experiments e ON e.id=p.experiment_id
               LEFT JOIN observations o ON o.word_id=p.word_id AND o.query_id=p.query_id
               WHERE p.run_id=? GROUP BY p.quadrant ORDER BY p.quadrant""", (run_id,)).fetchall()
        quadrants = {name: {key: 0 for key in ("planned", "known_before", "oracle_calls", "valid", "invalid", "uncertain")}
                     for name in ("AA", "AE", "EA", "EE")}
        for row in quadrant_rows:
            quadrants[row["quadrant"]] = {key: int(row[key] or 0) for key in quadrants[row["quadrant"]]}
        anchor_words = [word for word in words if word["role"] == "anchor"]
        exploratory_words = [word for word in words if word["role"] == "exploratory"]
        anchor_query_rows = [query for query in selected_queries if query["role"] == "anchor"]
        exploratory_query_rows = [query for query in selected_queries if query["role"] == "exploratory"]
        overlap = {"anchor_words_already_represented": sum(word["binary_degree"] > 0 for word in anchor_words),
            "anchor_words_total": len(anchor_words),
            "anchor_queries_already_represented": sum(query["binary_degree"] > 0 for query in anchor_query_rows),
            "anchor_queries_total": len(anchor_query_rows),
            "exploratory_words_with_prior_observations": sum(word["binary_degree"] > 0 for word in exploratory_words),
            "exploratory_queries_with_prior_observations": sum(query["binary_degree"] > 0 for query in exploratory_query_rows)}
        connectivity = {"exploratory_words_connected_through_anchor_queries":
                        len(exploratory_words) if anchor_query_rows else 0,
                        "exploratory_queries_connected_through_anchor_words":
                        len(exploratory_query_rows) if anchor_words else 0}
        anchor_shortage = {
            "words": max(0, int(config.get("anchor_words_requested", 0)) - len(anchor_words)),
            "queries": max(0, int(config.get("anchor_queries_requested", 0)) - len(anchor_query_rows)),
        }
        warnings = []
        if anchor_shortage["words"]:
            warnings.append(f"Only {len(anchor_words)} eligible anchor words were available; "
                            f"{anchor_shortage['words']} slots were filled with exploratory words.")
        if anchor_shortage["queries"]:
            warnings.append(f"Only {len(anchor_query_rows)} eligible anchor queries were available; "
                            f"{anchor_shortage['queries']} slots were filled with exploratory queries.")
        payload = {"run": dict(run), "query_population": query_ids, "selected_queries": selected_queries,
                   "anchor_plan": {"anchor_words": len(anchor_words), "exploratory_words": len(exploratory_words),
                                   "anchor_queries": len(anchor_query_rows),
                                   "exploratory_queries": len(exploratory_query_rows)},
                   "anchor_shortage": anchor_shortage, "warnings": warnings,
                   "quadrants": quadrants, "overlap": overlap, "connectivity": connectivity, "words": words,
                   "signatures": signatures, "word_similarity": self._word_similarities(signatures),
                   "summary": summary}
        output.write_text(self._render_text(payload), encoding="utf-8")
        json_path = output.with_suffix(".json")
        json_path.write_text(json.dumps(payload, indent=2, default=str), encoding="utf-8")
        self.db.connection.execute("UPDATE experiment_runs SET report_path=? WHERE id=?", (str(output), run_id))
        self.db.connection.commit()
        return output, json_path, payload

    @staticmethod
    def _word_similarities(signatures: list[dict]) -> list[dict]:
        output = []
        for index, left in enumerate(signatures):
            for right in signatures[index + 1:]:
                shared_queries = set(left["answers"]) & set(right["answers"])
                binary = [query for query in shared_queries
                          if left["answers"][query] != "?" and right["answers"][query] != "?"]
                left_valid = {query for query, value in left["answers"].items() if value == "+"}
                right_valid = {query for query, value in right["answers"].items() if value == "+"}
                union = left_valid | right_valid
                output.append({"left_word": left["word"], "right_word": right["word"],
                    "shared": len(shared_queries), "binary_shared": len(binary),
                    "agreement_rate": sum(left["answers"][query] == right["answers"][query]
                                          for query in binary) / len(binary) if binary else None,
                    "valid_jaccard": len(left_valid & right_valid) / len(union) if union else None})
        return output

    @staticmethod
    def _render_text(payload: dict) -> str:
        run = payload["run"]
        lines = ["PROBE SWEEP", "", "CONFIGURATION", f"run: {run['id']}", f"seed: {run['seed']}",
                 f"query population: {len(payload['query_population'])}", f"oracle: {run['oracle']}"]
        lines += ["", "ANCHOR PLAN", f"words: {payload['anchor_plan']['anchor_words']} anchor / "
                  f"{payload['anchor_plan']['exploratory_words']} exploratory",
                  f"queries: {payload['anchor_plan']['anchor_queries']} anchor / "
                  f"{payload['anchor_plan']['exploratory_queries']} exploratory",
                  f"shortage: {payload['anchor_shortage']}",
                  f"overlap: {payload['overlap']}", f"connectivity: {payload['connectivity']}", "", "SELECTED QUERIES"]
        if payload["warnings"]:
            insert_at = lines.index("SELECTED QUERIES")
            lines[insert_at:insert_at] = ["WARNINGS", *payload["warnings"], ""]
        for query in payload["selected_queries"]:
            lines.append(f"Q{query['query_id']} [{query['role']}] degree={query['binary_degree']} "
                         f"valid={query['valid_count']} invalid={query['invalid_count']} "
                         f"H={query['entropy']:.3f} score={query['anchor_score']}  {query['template']}")
        lines += ["", "QUADRANT SUMMARY",
                  "AA reinforce/calibrate; AE locate new queries; EA locate new words; EE discover novel structure"]
        lines += [f"{name}: {values}" for name, values in payload["quadrants"].items()]
        for word in payload["words"]:
            lines += ["", "=" * 60, f"WORD — {word['word']}", "=" * 60,
                f"role: {word['role']}  binary degree: {word['binary_degree']} "
                f"valid: {word['valid_count']} invalid: {word['invalid_count']} H: {word['entropy']:.3f} "
                f"anchor score: {word['anchor_score']}",
                f"known partition utility: {word['known_partition_utility']:.6f}",
                f"exploration value: {word['exploration_value']:.6f}", f"coverage: {word['coverage']:.3f}",
                f"selection: {word['reason']}", f"oracle time: {word['oracle_seconds']:.3f}s"]
            for judgment in ("VALID", "INVALID", "UNCERTAIN"):
                lines += ["", f"{judgment} QUERIES"]
                lines += [f"Q{item['query_id']}  {item['template']} [{item['source']}]"
                          for item in word["observations"][judgment]] or ["(none)"]
        lines += ["", "=" * 60, "SPARSE SIGNATURE TABLE", "=" * 60]
        lines += [item["word"] + "  " + "  ".join(f"Q{q}:{v}" for q, v in item["answers"].items())
                  for item in payload["signatures"]]
        lines += ["", "WORD PAIR OVERLAP"]
        for item in payload["word_similarity"]:
            agreement = "n/a" if item["agreement_rate"] is None else f"{item['agreement_rate']:.3f}"
            lines.append(f"{item['left_word']} / {item['right_word']}: shared={item['shared']}, agreement={agreement}")
        lines += ["", "=" * 60, "SUMMARY", "=" * 60]
        lines += [f"{key}: {value}" for key, value in payload["summary"].items()]
        return "\n".join(lines) + "\n"
