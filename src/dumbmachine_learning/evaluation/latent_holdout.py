from __future__ import annotations
from forbantearny.config import resource_path

import json
import math
import random
import statistics
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Sequence

import numpy as np
from scipy.optimize import minimize
from scipy.special import expit

from tqdm import tqdm

from ..db.database import Database
from ..queries.generation import query_text

Cell = tuple[int, int, int]

ENTROPY_BINS = (0.5, 0.8)
PERMISSIVENESS_BOUNDS = (0.0, 0.1, 0.2, 0.4, 0.6, 0.8, 0.9, 1.0)


def binary_entropy(probability: float) -> float:
    if probability <= 0 or probability >= 1:
        return 0.0
    return -probability * math.log2(probability) - (1 - probability) * math.log2(1 - probability)


def entropy_bin(entropy: float) -> str:
    return "low" if entropy < ENTROPY_BINS[0] else "medium" if entropy < ENTROPY_BINS[1] else "high"


def permissiveness_bin(probability: float) -> str:
    for low, high in zip(PERMISSIVENESS_BOUNDS, PERMISSIVENESS_BOUNDS[1:]):
        if probability < high or high == 1.0:
            return f"{low:.2f}-{high:.2f}"
    raise AssertionError("probability outside [0,1]")


def iterative_supported_core(cells: Sequence[Cell], min_word_observations: int,
                             min_query_observations: int) -> list[Cell]:
    """Return the bipartite k-core using edge existence only, never hidden labels."""
    current = list(dict.fromkeys(cells))
    while True:
        word_degree: dict[int, int] = {}
        query_degree: dict[int, int] = {}
        for word, query, _ in current:
            word_degree[word] = word_degree.get(word, 0) + 1
            query_degree[query] = query_degree.get(query, 0) + 1
        kept = [cell for cell in current if word_degree[cell[0]] >= min_word_observations
                and query_degree[cell[1]] >= min_query_observations]
        if len(kept) == len(current):
            return kept
        current = kept


def bipartite_components(cells: Sequence[Cell]) -> list[dict]:
    edge_map = {(word, query): label for word, query, label in cells}
    word_queries: dict[int, set[int]] = {}
    query_words: dict[int, set[int]] = {}
    for word, query, _ in cells:
        word_queries.setdefault(word, set()).add(query)
        query_words.setdefault(query, set()).add(word)
    unseen_words = set(word_queries)
    components = []
    while unseen_words:
        seed = min(unseen_words)
        words, queries = set(), set()
        word_stack, query_stack = [seed], []
        while word_stack or query_stack:
            while word_stack:
                word = word_stack.pop()
                if word in words:
                    continue
                words.add(word)
                unseen_words.discard(word)
                query_stack.extend(word_queries.get(word, ()))
            while query_stack:
                query = query_stack.pop()
                if query in queries:
                    continue
                queries.add(query)
                word_stack.extend(query_words.get(query, ()))
        component_cells = [(word, query, edge_map[(word, query)]) for word in words
                           for query in word_queries[word] if query in queries]
        components.append({"words": words, "queries": queries, "cells": component_cells})
    return sorted(components, key=lambda item: (-len(item["cells"]), -len(item["words"]), min(item["words"])))


def supported_holdout(cells: Sequence[Cell], fraction: float, seed: int,
                      min_support: int = 3) -> tuple[list[Cell], list[Cell]]:
    if not 0 < fraction < 1:
        raise ValueError("holdout must be between zero and one")
    binary = list(dict.fromkeys(cells))
    row_counts: dict[int, int] = {}
    col_counts: dict[int, int] = {}
    for word, query, _ in binary:
        row_counts[word] = row_counts.get(word, 0) + 1
        col_counts[query] = col_counts.get(query, 0) + 1
    shuffled = binary.copy()
    random.Random(seed).shuffle(shuffled)
    target = round(len(binary) * fraction)
    held: list[Cell] = []
    held_keys: set[tuple[int, int]] = set()
    for cell in shuffled:
        word, query, _ = cell
        if len(held) >= target:
            break
        if row_counts[word] - 1 >= min_support and col_counts[query] - 1 >= min_support:
            held.append(cell)
            held_keys.add((word, query))
            row_counts[word] -= 1
            col_counts[query] -= 1
    train = [cell for cell in binary if (cell[0], cell[1]) not in held_keys]
    return train, held


def _clamp(value: float) -> float:
    return min(1 - 1e-9, max(1e-9, value))


def metrics(truth: Sequence[int], probabilities: Sequence[float]) -> dict[str, float | None]:
    if len(truth) == 0:
        return {key: None for key in ("accuracy", "balanced_accuracy", "log_loss", "brier", "roc_auc")}
    predictions = [int(p >= 0.5) for p in probabilities]
    accuracy = sum(a == b for a, b in zip(truth, predictions)) / len(truth)
    recalls = []
    for label in (0, 1):
        indices = [i for i, value in enumerate(truth) if value == label]
        if indices:
            recalls.append(sum(predictions[i] == label for i in indices) / len(indices))
    balanced = statistics.mean(recalls) if recalls else None
    log_loss = -sum(y * math.log(_clamp(p)) + (1 - y) * math.log(_clamp(1 - p))
                    for y, p in zip(truth, probabilities)) / len(truth)
    brier = sum((p - y) ** 2 for y, p in zip(truth, probabilities)) / len(truth)
    positive = [p for y, p in zip(truth, probabilities) if y == 1]
    negative = [p for y, p in zip(truth, probabilities) if y == 0]
    auc = None if not positive or not negative else sum(
        1.0 if p > n else 0.5 if p == n else 0.0 for p in positive for n in negative
    ) / (len(positive) * len(negative))
    return {"accuracy": accuracy, "balanced_accuracy": balanced, "log_loss": log_loss,
            "brier": brier, "roc_auc": auc}


class BiasLatentModel:
    """Deterministic NumPy/SciPy logistic matrix factorization; rank zero is bias-only."""
    def __init__(self, rank: int, regularization: float = 0.1, epochs: int = 300,
                 learning_rate: float = 0.05, seed: int = 0) -> None:
        self.rank, self.regularization, self.epochs = rank, regularization, epochs
        self.learning_rate, self.seed = learning_rate, seed

    def fit(self, cells: Sequence[Cell]) -> "BiasLatentModel":
        if not cells:
            raise ValueError("cannot fit a latent model without observations")
        self.words = sorted({cell[0] for cell in cells})
        self.queries = sorted({cell[1] for cell in cells})
        self.wi = {value: index for index, value in enumerate(self.words)}
        self.qi = {value: index for index, value in enumerate(self.queries)}
        word_index = np.fromiter((self.wi[cell[0]] for cell in cells), dtype=np.intp)
        query_index = np.fromiter((self.qi[cell[1]] for cell in cells), dtype=np.intp)
        labels = np.fromiter((cell[2] for cell in cells), dtype=np.float64)
        mean = float(labels.mean())
        self.mu = math.log(_clamp(mean) / _clamp(1 - mean))
        nw, nq, rank = len(self.words), len(self.queries), self.rank
        rng = np.random.default_rng(self.seed)
        initial = np.concatenate((np.array([self.mu]), np.zeros(nw + nq),
            rng.uniform(-.05, .05, nw * rank), rng.uniform(-.05, .05, nq * rank)))

        def unpack(values):
            offset = 1
            wb = values[offset:offset + nw]; offset += nw
            qb = values[offset:offset + nq]; offset += nq
            wf = values[offset:offset + nw * rank].reshape(nw, rank); offset += nw * rank
            qf = values[offset:].reshape(nq, rank)
            return values[0], wb, qb, wf, qf

        def objective(values):
            mu, wb, qb, wf, qf = unpack(values)
            logits = mu + wb[word_index] + qb[query_index]
            if rank:
                logits += np.einsum("ij,ij->i", wf[word_index], qf[query_index])
            loss = np.logaddexp(0.0, logits).sum() - labels @ logits
            error = expit(logits) - labels
            grad_mu = np.array([error.sum()])
            grad_wb = np.bincount(word_index, weights=error, minlength=nw) + self.regularization * wb
            grad_qb = np.bincount(query_index, weights=error, minlength=nq) + self.regularization * qb
            if rank:
                grad_wf = self.regularization * wf.copy()
                grad_qf = self.regularization * qf.copy()
                np.add.at(grad_wf, word_index, error[:, None] * qf[query_index])
                np.add.at(grad_qf, query_index, error[:, None] * wf[word_index])
            else:
                grad_wf, grad_qf = wf, qf
            penalty = .5 * self.regularization * (
                wb @ wb + qb @ qb + np.square(wf).sum() + np.square(qf).sum())
            gradient = np.concatenate((grad_mu, grad_wb, grad_qb, grad_wf.ravel(), grad_qf.ravel()))
            return float(loss + penalty), gradient

        result = minimize(objective, initial, method="L-BFGS-B", jac=True,
                          options={"maxiter": self.epochs, "ftol": 1e-9, "gtol": 1e-5})
        self.optimization_result = {"success": bool(result.success), "status": int(result.status),
                                    "iterations": int(result.nit), "objective": float(result.fun),
                                    "message": str(result.message)}
        self.mu, self.word_bias, self.query_bias, self.word_factors, self.query_factors = unpack(result.x)
        return self

    def _predict_indices(self, i: int, j: int) -> float:
        value = self.mu + self.word_bias[i] + self.query_bias[j]
        value += float(self.word_factors[i] @ self.query_factors[j])
        return float(expit(value))

    def predict(self, word: int, query: int) -> float:
        return self._predict_indices(self.wi[word], self.qi[query])


def baseline_predictions(train: Sequence[Cell], test: Sequence[Cell]) -> dict[str, list[float]]:
    valid = sum(cell[2] for cell in train)
    global_probability = (valid + 1) / (len(train) + 2)
    word_counts: dict[int, list[int]] = {}
    query_counts: dict[int, list[int]] = {}
    for word, query, label in train:
        word_counts.setdefault(word, [0, 0])[label] += 1
        query_counts.setdefault(query, [0, 0])[label] += 1
    def smoothed(counts):
        return (counts[1] + 1) / (sum(counts) + 2)
    return {
        "global": [global_probability] * len(test),
        "query-only": [smoothed(query_counts[q]) if q in query_counts else global_probability for _, q, _ in test],
        "word-only": [smoothed(word_counts[w]) if w in word_counts else global_probability for w, _, _ in test],
    }


@dataclass(frozen=True)
class LatentHoldoutResult:
    run_id: int
    report_path: Path
    json_path: Path
    details_path: Path | None = None


class LatentHoldoutExperiment:
    def __init__(self, db: Database) -> None:
        self.db = db

    def run(self, source_run_ids: Sequence[int] | None = None, holdout: float = 0.2, splits: int = 20,
            seed: int = 42, ranks: Sequence[int] = (1, 2, 3, 4, 6),
            regularization: float = 0.1, output: Path | None = None,
            min_support: int = 3, source: str | None = None,
            min_word_observations: int = 5, min_query_observations: int = 5,
            progress: bool = False,
            include_prediction_details: bool = False) -> LatentHoldoutResult:
        source_run_ids = list(source_run_ids or [])
        # Preserve the former direct API while allowing explicit canonical mode
        # to ignore optional provenance run IDs.
        if source is None:
            source = "run" if source_run_ids else "canonical"
        if source not in {"canonical", "run"}:
            raise ValueError("source must be canonical or run")
        if source == "run" and not source_run_ids:
            raise ValueError("run source requires at least one probe run ID")
        if not ranks or any(rank < 1 for rank in ranks):
            raise ValueError("at least one positive latent rank is required")
        if splits < 1:
            raise ValueError("splits must be positive")
        config = {"source": source, "source_run_ids": source_run_ids, "holdout": holdout, "splits": splits,
                  "ranks": list(ranks), "regularization": regularization, "min_support": min_support,
                  "min_word_observations": min_word_observations,
                  "min_query_observations": min_query_observations, "component": "largest",
                  "entropy_thresholds": list(ENTROPY_BINS),
                  "permissiveness_bounds": list(PERMISSIVENESS_BOUNDS),
                  "include_prediction_details": include_prediction_details}
        with self.db.transaction():
            cur = self.db.connection.execute(
                """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,config_json,report_path)
                   VALUES ('latent-holdout',?,?,?,?,?,?)""",
                (seed, len(source_run_ids) if source == "run" else 1, splits, "none", json.dumps(config, sort_keys=True),
                 str(output) if output else None))
            run_id = int(cur.lastrowid)
        all_results = []
        source_count = 1 if source == "canonical" else len(source_run_ids)
        progress_bar = tqdm(total=source_count * (splits + 3) + 1,
                            desc="Latent holdout", unit="stage", disable=not progress,
                            dynamic_ncols=True)
        try:
            progress_bar.set_postfix(stage="loading graph", refresh=True)
            if source == "canonical":
                datasets = [self._load_canonical(min_word_observations, min_query_observations)]
            else:
                datasets = [self._load_run_pairs(source_id) for source_id in source_run_ids]
            progress_bar.update(source_count)
            for dataset in datasets:
                source_id, cells, uncertain = dataset["source_id"], dataset["cells"], dataset["uncertain"]
                words, queries = {cell[0] for cell in cells}, {cell[1] for cell in cells}
                if not cells:
                    raise ValueError(f"source {source_id} has no supported binary observations")
                group = str(source_id)
                self.db.connection.executemany(
                    """INSERT INTO latent_evaluation_edges(evaluation_run_id,source_group,word_id,query_id,judgment)
                       VALUES (?,?,?,?,?)""", ((run_id, group, *cell) for cell in cells))
                self.db.connection.commit()
                progress_bar.set_postfix(stage=f"source {source_id}: manifest", refresh=True)
                progress_bar.update(1)
                split_results = []
                for index in range(splits):
                    progress_bar.set_postfix(stage=f"source {source_id}: split {index + 1}/{splits}", refresh=True)
                    split_results.append(self._evaluate_split(cells, holdout, seed + index, ranks,
                                         regularization, min_support, index, uncertain))
                    progress_bar.update(1)
                all_results.append({"source": source_id, "source_run_id": source_id if source != "canonical" else None,
                    "words": len(words), "queries": len(queries),
                    "binary_observations": len(cells), "uncertain_excluded": uncertain,
                    "valid_fraction": sum(cell[2] for cell in cells) / len(cells) if cells else None,
                    "graph": dataset["graph"], "provenance": dataset["provenance"],
                    "splits": split_results, "aggregate": self._aggregate(split_results),
                    "latent_vs_bias": self._paired(split_results, ranks),
                    "entropy_stratification": self._aggregate_strata(split_results, "entropy_strata"),
                    "permissiveness_stratification": self._aggregate_strata(split_results, "permissiveness_strata"),
                    "latent_vs_query_by_entropy": self._paired_by_entropy(split_results, ranks),
                    "query_diagnostics": self._query_diagnostics(split_results, min(ranks))})
                progress_bar.set_postfix(stage=f"source {source_id}: aggregating", refresh=True)
                progress_bar.update(1)
            progress_bar.set_postfix(stage="writing reports", refresh=True)
            report = output or (resource_path('data') / 'reports') / f"latent-holdout-run-{run_id}.txt"
            report.parent.mkdir(parents=True, exist_ok=True)
            json_path = report.with_suffix(".json")
            details_path = (json_path.with_name(f"{json_path.stem}-details.json")
                            if include_prediction_details else None)
            if details_path is not None:
                details_payload = {"report_format_version": 2, "run_id": run_id,
                    "sources": [{"source": item["source"],
                        "splits": [{"split": split["split"], "split_seed": split["split_seed"],
                                    "heldout_details": split["heldout_details"]}
                                   for split in item["splits"]]}
                        for item in all_results]}
                details_path.write_text(json.dumps(details_payload, indent=2), encoding="utf-8")
            for item in all_results:
                for split in item["splits"]:
                    split.pop("heldout_details", None)
            payload = {"report_format_version": 2,
                       "prediction_details_included": include_prediction_details,
                       "prediction_details": {"included": include_prediction_details,
                                              "path": details_path.name if details_path else None},
                       "run_id": run_id, "configuration": config, "sources": all_results,
                       "combined": self._combined(all_results)}
            report.write_text(self._render(payload), encoding="utf-8")
            json_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
            self.db.connection.execute(
                """UPDATE experiment_runs SET status='complete',report_path=?,completed_at=CURRENT_TIMESTAMP,
                   updated_at=CURRENT_TIMESTAMP WHERE id=?""", (str(report), run_id))
            self.db.connection.commit()
            progress_bar.update(1)
            return LatentHoldoutResult(run_id, report, json_path, details_path)
        except BaseException:
            self.db.connection.execute("UPDATE experiment_runs SET status='failed' WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            progress_bar.close()

    def _load_run_pairs(self, run_id: int) -> dict:
        run = self.db.connection.execute("SELECT kind,status FROM experiment_runs WHERE id=?", (run_id,)).fetchone()
        if run is None or run["kind"] != "probe-sweep":
            raise ValueError(f"run {run_id} is not a probe sweep")
        rows = self.db.connection.execute(
            """SELECT p.word_id,p.query_id,o.judgment,o.oracle FROM experiment_probe_pairs p
               JOIN observations o ON o.word_id=p.word_id AND o.query_id=p.query_id
               WHERE p.run_id=? AND p.status='complete'""", (run_id,)).fetchall()
        uncertain = sum(int(row["judgment"]) == 2 for row in rows)
        cells = [(int(row["word_id"]), int(row["query_id"]), int(row["judgment"]))
                 for row in rows if int(row["judgment"]) in (0, 1)]
        return {"source_id": run_id, "cells": cells, "uncertain": uncertain,
                "graph": self._graph_diagnostics(cells, bipartite_components(cells)),
                "provenance": self._source_counts(rows)}

    def _load_canonical(self, min_word: int, min_query: int,
                        include_unpruned_stats: bool = True) -> dict:
        counts = (self.db.connection.execute(
            """SELECT COUNT(*) edges,COUNT(DISTINCT word_id) words,COUNT(DISTINCT query_id) queries
               FROM observations WHERE judgment IN (0,1)""").fetchone()
                  if include_unpruned_stats else None)
        uncertain = int(self.db.connection.execute(
            "SELECT COUNT(*) FROM observations WHERE judgment=2").fetchone()[0])
        # Pre-prune in SQLite so millions of one-off provenance edges never enter
        # Python memory. The temporary table contains only observed edges.
        self.db.connection.execute("DROP TABLE IF EXISTS temp.latent_supported_core")
        self.db.connection.execute(
            """CREATE TEMP TABLE latent_supported_core(
                 word_id INTEGER NOT NULL,query_id INTEGER NOT NULL,judgment INTEGER NOT NULL,oracle TEXT NOT NULL,
                 PRIMARY KEY(word_id,query_id)) WITHOUT ROWID""")
        self.db.connection.execute(
            """INSERT INTO latent_supported_core
               SELECT o.word_id,o.query_id,o.judgment,o.oracle FROM observations o
               WHERE o.judgment IN (0,1)
                 AND o.word_id IN (SELECT word_id FROM observations WHERE judgment IN (0,1)
                                   GROUP BY word_id HAVING COUNT(*)>=?)
                 AND o.query_id IN (SELECT query_id FROM observations WHERE judgment IN (0,1)
                                    GROUP BY query_id HAVING COUNT(*)>=?)""", (min_word, min_query))
        while True:
            cursor = self.db.connection.execute(
                """DELETE FROM latent_supported_core WHERE word_id IN
                     (SELECT word_id FROM latent_supported_core GROUP BY word_id HAVING COUNT(*)<?)
                   OR query_id IN
                     (SELECT query_id FROM latent_supported_core GROUP BY query_id HAVING COUNT(*)<?)""",
                (min_word, min_query))
            if cursor.rowcount == 0:
                break
        rows = self.db.connection.execute(
            "SELECT word_id,query_id,judgment,oracle FROM latent_supported_core ORDER BY word_id,query_id").fetchall()
        core = [(int(row["word_id"]), int(row["query_id"]), int(row["judgment"])) for row in rows]
        components = bipartite_components(core)
        selected = components[0]["cells"] if components else []
        component_summary = [{"words": len(item["words"]), "queries": len(item["queries"]),
                              "observations": len(item["cells"])} for item in components]
        graph = self._graph_diagnostics(selected, components)
        graph.update({"binary_before_pruning": int(counts["edges"]) if counts else None,
                      "words_before_pruning": int(counts["words"]) if counts else None,
                      "queries_before_pruning": int(counts["queries"]) if counts else None,
                      "min_word_support": min_word,
                      "min_query_support": min_query, "components": component_summary,
                      "selected_component": "largest"})
        selected_pairs = {(cell[0], cell[1]) for cell in selected}
        selected_rows = [row for row in rows if (int(row["word_id"]), int(row["query_id"])) in selected_pairs]
        return {"source_id": "canonical", "cells": selected, "uncertain": uncertain,
                "graph": graph, "provenance": self._source_counts(selected_rows)}

    @staticmethod
    def _source_counts(rows) -> dict[str, int]:
        return {"provenance": sum(row["oracle"] == "provenance" for row in rows),
                "oracle": sum(row["oracle"] != "provenance" for row in rows)}

    @staticmethod
    def _graph_diagnostics(cells: Sequence[Cell], components) -> dict:
        word_degree: dict[int, int] = {}
        query_degree: dict[int, int] = {}
        for word, query, _ in cells:
            word_degree[word] = word_degree.get(word, 0) + 1
            query_degree[query] = query_degree.get(query, 0) + 1
        def distribution(values):
            values = list(values)
            return ({"min": min(values), "median": statistics.median(values),
                     "mean": statistics.mean(values), "max": max(values)} if values else None)
        denominator = len(word_degree) * len(query_degree)
        return {"binary_after_pruning": len(cells), "words_after_pruning": len(word_degree),
                "queries_after_pruning": len(query_degree), "component_count": len(components),
                "word_degree": distribution(word_degree.values()),
                "query_degree": distribution(query_degree.values()),
                "density": len(cells) / denominator if denominator else 0.0}

    def _evaluate_split(self, cells, fraction, split_seed, ranks, regularization, min_support, index,
                        uncertain_excluded=0):
        train, held = supported_holdout(cells, fraction, split_seed, min_support)
        truth = [cell[2] for cell in held]
        predictions = baseline_predictions(train, held)
        bias = BiasLatentModel(0, regularization, seed=split_seed).fit(train)
        predictions["word+query-bias"] = [bias.predict(w, q) for w, q, _ in held]
        for rank in ranks:
            model = BiasLatentModel(rank, regularization, seed=split_seed + rank * 1000).fit(train)
            predictions[f"latent-rank-{rank}"] = [model.predict(w, q) for w, q, _ in held]
        query_counts: dict[int, list[int]] = {}
        for _, query, label in train:
            query_counts.setdefault(query, [0, 0])[label] += 1
        query_probability = {query: (counts[1] + 1) / (sum(counts) + 2)
                             for query, counts in query_counts.items()}
        global_probability = (sum(cell[2] for cell in train) + 1) / (len(train) + 2)
        details = []
        for position, (word, query, label) in enumerate(held):
            probability = query_probability.get(query, global_probability)
            details.append({"word_id": word, "query_id": query, "truth": label,
                "training_query_probability": probability, "training_query_entropy": binary_entropy(probability),
                "entropy_bin": entropy_bin(binary_entropy(probability)),
                "permissiveness_bin": permissiveness_bin(probability),
                "predictions": {name: values[position] for name, values in predictions.items()}})

        def summarize(groups: dict[str, list[int]]) -> dict:
            output = {}
            for name, indices in groups.items():
                labels = [truth[index] for index in indices]
                output[name] = {"heldout_cells": len(indices), "heldout_valid": sum(labels),
                    "heldout_invalid": len(labels) - sum(labels),
                    "distinct_queries": len({held[index][1] for index in indices}),
                    "query_ids": sorted({held[index][1] for index in indices}),
                    "valid_fraction": sum(labels) / len(labels) if labels else None,
                    "metrics": {model_name: metrics(labels, [values[index] for index in indices])
                                for model_name, values in predictions.items()}}
            return output
        entropy_groups = {name: [index for index, item in enumerate(details) if item["entropy_bin"] == name]
                          for name in ("low", "medium", "high")}
        permissiveness_groups = {f"{low:.2f}-{high:.2f}": [index for index, item in enumerate(details)
            if item["permissiveness_bin"] == f"{low:.2f}-{high:.2f}"]
            for low, high in zip(PERMISSIVENESS_BOUNDS, PERMISSIVENESS_BOUNDS[1:])}
        row_support = [sum(cell[0] == word for cell in train) for word in {cell[0] for cell in train}]
        col_support = [sum(cell[1] == query for cell in train) for query in {cell[1] for cell in train}]
        samples = [{"word_id": w, "query_id": q, "truth": y,
                    "predictions": {name: values[pos] for name, values in predictions.items()}}
                   for pos, (w, q, y) in enumerate(held[:10])]
        reference = f"latent-rank-{max(ranks)}"
        diagnostics = []
        for pos, (word, query, truth_value) in enumerate(held):
            bias_error = abs(truth_value - predictions["word+query-bias"][pos])
            latent_error = abs(truth_value - predictions[reference][pos])
            diagnostics.append({"word_id": word, "query_id": query, "truth": truth_value,
                "bias_probability": predictions["word+query-bias"][pos],
                "latent_probability": predictions[reference][pos],
                "latent_error_improvement": bias_error - latent_error})
        diagnostics.sort(key=lambda item: item["latent_error_improvement"], reverse=True)
        return {"split": index, "split_seed": split_seed, "training_cells": len(train),
            "heldout_cells": len(held), "actual_holdout_fraction": len(held) / len(cells) if cells else 0,
            "uncertain_excluded": uncertain_excluded,
            "heldout_valid": sum(truth), "heldout_invalid": len(truth) - sum(truth),
            "training_valid_fraction": sum(cell[2] for cell in train) / len(train) if train else None,
            "holdout_valid_fraction": sum(truth) / len(truth) if truth else None,
            "row_support": self._distribution(row_support), "query_support": self._distribution(col_support),
            "metrics": {name: metrics(truth, values) for name, values in predictions.items()},
            "entropy_strata": summarize(entropy_groups),
            "permissiveness_strata": summarize(permissiveness_groups),
            "heldout_details": details,
            "prediction_sample": samples,
            "best_latent_corrections": diagnostics[:5], "worst_latent_mistakes": diagnostics[-5:]}

    @staticmethod
    def _distribution(values):
        return {"min": min(values), "median": statistics.median(values), "max": max(values)} if values else None

    @staticmethod
    def _aggregate(splits):
        names = sorted({name for split in splits for name in split["metrics"]})
        output = {}
        for name in names:
            output[name] = {}
            for metric_name in ("accuracy", "balanced_accuracy", "log_loss", "brier", "roc_auc"):
                values = [split["metrics"][name][metric_name] for split in splits
                          if split["metrics"][name][metric_name] is not None]
                output[name][metric_name] = ({"mean": statistics.mean(values),
                    "stddev": statistics.pstdev(values), "min": min(values), "max": max(values)} if values else None)
        return output

    @staticmethod
    def _aggregate_strata(splits, field):
        bin_names = list(splits[0][field]) if splits else []
        total_held = sum(split["heldout_cells"] for split in splits)
        output = {}
        for bin_name in bin_names:
            entries = [split[field][bin_name] for split in splits]
            cells = sum(entry["heldout_cells"] for entry in entries)
            model_names = sorted({name for entry in entries for name in entry["metrics"]})
            model_metrics = {}
            for model_name in model_names:
                model_metrics[model_name] = {}
                for metric_name in ("accuracy", "balanced_accuracy", "log_loss", "brier", "roc_auc"):
                    values = [entry["metrics"][model_name][metric_name] for entry in entries
                              if entry["metrics"][model_name][metric_name] is not None]
                    model_metrics[model_name][metric_name] = ({"mean": statistics.mean(values),
                        "stddev": statistics.pstdev(values), "min": min(values), "max": max(values)}
                        if values else None)
            output[bin_name] = {"heldout_cells": cells,
                "holdout_percentage": cells / total_held if total_held else 0.0,
                "heldout_valid": sum(entry["heldout_valid"] for entry in entries),
                "heldout_invalid": sum(entry["heldout_invalid"] for entry in entries),
                "distinct_queries": len({query for entry in entries for query in entry["query_ids"]}),
                "distinct_queries_per_split": [entry["distinct_queries"] for entry in entries],
                "metrics": model_metrics}
        return output

    @staticmethod
    def _paired_by_entropy(splits, ranks):
        output = {}
        for bin_name in ("low", "medium", "high"):
            output[bin_name] = {}
            for rank in ranks:
                model = f"latent-rank-{rank}"
                records = []
                for split in splits:
                    metrics_by_model = split["entropy_strata"][bin_name]["metrics"]
                    query, latent = metrics_by_model["query-only"], metrics_by_model[model]
                    records.append((query, latent))
                def paired(metric_name, higher_is_better):
                    pairs = [(q[metric_name], latent[metric_name]) for q, latent in records
                             if q[metric_name] is not None and latent[metric_name] is not None]
                    differences = [(b - a) if higher_is_better else (a - b) for a, b in pairs]
                    return {"mean_difference": statistics.mean(differences) if differences else None,
                        "better_equal_worse": [sum(value > 0 for value in differences),
                                                sum(value == 0 for value in differences),
                                                sum(value < 0 for value in differences)]}
                output[bin_name][model] = {
                    "balanced_accuracy": paired("balanced_accuracy", True),
                    "log_loss": paired("log_loss", False),
                    "brier": paired("brier", False)}
        return output

    def _query_diagnostics(self, splits, diagnostic_rank):
        by_query: dict[int, list[dict]] = {}
        for split in splits:
            for item in split["heldout_details"]:
                by_query.setdefault(item["query_id"], []).append(item)
        rows = []
        latent_name = f"latent-rank-{diagnostic_rank}"
        for query_id, items in by_query.items():
            truth = [item["truth"] for item in items]
            query_loss = metrics(truth, [item["predictions"]["query-only"] for item in items])["log_loss"]
            latent_loss = metrics(truth, [item["predictions"][latent_name] for item in items])["log_loss"]
            rows.append({"query_id": query_id, "template": query_text(self.db, query_id),
                "mean_training_valid_probability": statistics.mean(item["training_query_probability"] for item in items),
                "mean_training_entropy": statistics.mean(item["training_query_entropy"] for item in items),
                "heldout_predictions": len(items), "query_only_log_loss": query_loss,
                "latent_log_loss": latent_loss, "latent_log_loss_improvement": query_loss - latent_loss})
        x = [row["mean_training_entropy"] for row in rows]
        y = [row["latent_log_loss_improvement"] for row in rows]
        correlation = None
        if len(rows) >= 2 and statistics.pstdev(x) > 0 and statistics.pstdev(y) > 0:
            mx, my = statistics.mean(x), statistics.mean(y)
            correlation = sum((a - mx) * (b - my) for a, b in zip(x, y)) / math.sqrt(
                sum((a - mx) ** 2 for a in x) * sum((b - my) ** 2 for b in y))
        return {"diagnostic_rank": diagnostic_rank, "entropy_gain_pearson": correlation,
                "queries": sorted(rows, key=lambda row: (-row["mean_training_entropy"], row["query_id"])),
                "best_latent_improvements": sorted(rows, key=lambda row: -row["latent_log_loss_improvement"])[:10],
                "largest_latent_harms": sorted(rows, key=lambda row: row["latent_log_loss_improvement"])[:10]}

    @staticmethod
    def _paired(splits, ranks):
        output = {}
        for rank in ranks:
            name = f"latent-rank-{rank}"
            balanced = [(split["metrics"][name]["balanced_accuracy"],
                         split["metrics"]["word+query-bias"]["balanced_accuracy"]) for split in splits]
            balanced = [(a, b) for a, b in balanced if a is not None and b is not None]
            losses = [(split["metrics"]["word+query-bias"]["log_loss"],
                       split["metrics"][name]["log_loss"]) for split in splits]
            differences = [a - b for a, b in balanced]
            output[name] = {"balanced_accuracy_mean_difference": statistics.mean(differences) if differences else None,
                "balanced_better_equal_worse": [sum(a > b for a, b in balanced), sum(a == b for a, b in balanced),
                                                  sum(a < b for a, b in balanced)],
                "log_loss_improvement_mean": statistics.mean(a - b for a, b in losses) if losses else None,
                "log_loss_better_equal_worse": [sum(b < a for a, b in losses), sum(a == b for a, b in losses),
                                                  sum(b > a for a, b in losses)]}
        return output

    @staticmethod
    def _combined(results):
        return {"source_runs": len(results), "binary_observations": sum(item["binary_observations"] for item in results),
                "uncertain_excluded": sum(item["uncertain_excluded"] for item in results)}

    @staticmethod
    def _render(payload):
        config = payload["configuration"]
        lines = ["LATENT HELD-OUT PREDICTION", "", "SOURCE DATA",
                 f"source: {config['source']}", f"run IDs: {config['source_run_ids']}",
                 f"binary observations: {payload['combined']['binary_observations']}",
                 f"uncertain excluded: {payload['combined']['uncertain_excluded']}", "", "EVALUATION",
                 f"splits: {config['splits']}", f"holdout requested: {config['holdout']}",
                 f"minimum row/column training support: {config['min_support']}", f"ranks: {config['ranks']}"]
        if payload["prediction_details"]["included"]:
            lines += [f"full held-out prediction details: {payload['prediction_details']['path']}"]
        for source in payload["sources"]:
            title = "CANONICAL OBSERVATION GRAPH" if source["source"] == "canonical" else f"SOURCE PROBE RUN {source['source_run_id']}"
            lines += ["", "=" * 72, title, "=" * 72,
                      f"words: {source['words']}  queries: {source['queries']}  binary: {source['binary_observations']}",
                      f"graph: {source['graph']}", f"observation sources: {source['provenance']}",
                      "", "RESULTS", "MODEL                    bal_acc    log_loss    brier      accuracy"]
            for name, values in source["aggregate"].items():
                get = lambda key: values[key]["mean"] if values[key] else float("nan")
                lines.append(f"{name:<24} {get('balanced_accuracy'):>8.4f}    {get('log_loss'):>8.4f}   "
                             f"{get('brier'):>8.4f}   {get('accuracy'):>8.4f}")
            lines += ["", "LATENT VS BIAS-ONLY"]
            lines += [f"{name}: {values}" for name, values in source["latent_vs_bias"].items()]
            first = source["splits"][0]
            lines += ["", "HELD-OUT PREDICTION SAMPLE"]
            for item in first["prediction_sample"][:5]:
                values = "  ".join(f"{name}={value:.3f}" for name, value in item["predictions"].items())
                lines.append(f"word={item['word_id']} query=Q{item['query_id']} truth={item['truth']}  {values}")
            lines += ["", "BEST LATENT CORRECTIONS"]
            lines += [str(item) for item in first["best_latent_corrections"]]
            lines += ["", "WORST LATENT MISTAKES"]
            lines += [str(item) for item in first["worst_latent_mistakes"]]
            lines += ["", "QUERY ENTROPY STRATIFICATION"]
            lines += ["LOW H<0.50 bits (training p near 0 or 1)",
                      "MEDIUM 0.50<=H<0.80 bits", "HIGH H>=0.80 bits (training p nearer 0.5)"]
            for bin_name, band in source["entropy_stratification"].items():
                lines.append(f"{bin_name.upper()}: cells={band['heldout_cells']} "
                             f"coverage={band['holdout_percentage']:.1%} valid={band['heldout_valid']} "
                             f"invalid={band['heldout_invalid']} queries={band['distinct_queries']}")
                for model_name in ["query-only", *[f"latent-rank-{rank}" for rank in config["ranks"]]]:
                    model = band["metrics"][model_name]
                    bal = model["balanced_accuracy"]["mean"] if model["balanced_accuracy"] else float("nan")
                    loss = model["log_loss"]["mean"] if model["log_loss"] else float("nan")
                    brier = model["brier"]["mean"] if model["brier"] else float("nan")
                    lines.append(f"  {model_name:<20} balanced={bal:.4f} log_loss={loss:.4f} brier={brier:.4f}")
            lines += ["", "LATENT VS QUERY-ONLY BY ENTROPY"]
            for bin_name, comparisons in source["latent_vs_query_by_entropy"].items():
                lines.append(f"{bin_name.upper()}: {comparisons}")
            lines += ["", "QUERY PERMISSIVENESS BINS"]
            for bin_name, band in source["permissiveness_stratification"].items():
                lines.append(f"{bin_name}: cells={band['heldout_cells']} coverage={band['holdout_percentage']:.1%} "
                             f"valid={band['heldout_valid']} invalid={band['heldout_invalid']}")
            diagnostics = source["query_diagnostics"]
            lines += ["", "QUERY-LEVEL LATENT GAINS",
                      f"diagnostic rank: {diagnostics['diagnostic_rank']}",
                      f"entropy vs latent log-loss improvement Pearson: {diagnostics['entropy_gain_pearson']}",
                      "HIGH-ENTROPY QUERY EXAMPLES"]
            for item in diagnostics["queries"][:10]:
                lines.append(f"Q{item['query_id']} H={item['mean_training_entropy']:.3f} "
                             f"gain={item['latent_log_loss_improvement']:.4f} {item['template']}")
            lines += ["", "BEST QUERY-LEVEL LATENT IMPROVEMENTS"]
            lines += [str(item) for item in diagnostics["best_latent_improvements"][:5]]
            lines += ["", "LARGEST QUERY-LEVEL LATENT HARMS"]
            lines += [str(item) for item in diagnostics["largest_latent_harms"][:5]]
            lines += ["", "PER SPLIT"]
            lines += [f"split {item['split']} seed={item['split_seed']} train={item['training_cells']} "
                      f"held={item['heldout_cells']} actual={item['actual_holdout_fraction']:.3f}"
                      for item in source["splits"]]
        return "\n".join(lines) + "\n"
