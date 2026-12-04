from __future__ import annotations
from forbantearny.config import resource_path

import json
import math
import random
import statistics
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

import numpy as np
from scipy.special import expit
from tqdm import tqdm

from ..db.database import Database
from .endpoint_learning_curve import _distribution, fit_target, target_folds
from .latent_holdout import BiasLatentModel, Cell, LatentHoldoutExperiment, metrics


STRATEGIES = ("random", "query-entropy", "active-latent")
ACTIVE_SCORE = ("local Fisher predictive-variance reduction: p(q)(1-p(q)) times the "
                "mean squared regularized-Hessian influence on the remaining query logits")


def _entropy(probability: float) -> float:
    probability = min(1 - 1e-12, max(1e-12, probability))
    return -probability * math.log(probability) - (1 - probability) * math.log(1 - probability)


def choose_query(strategy: str, model: BiasLatentModel, candidates: Sequence[int],
                 revealed: Sequence[Cell], rank: int, rng: random.Random,
                 max_iterations: int = 100) -> int:
    """Choose from query IDs only; target labels enter solely through already revealed cells."""
    ordered = sorted(candidates)
    if not ordered:
        raise ValueError("cannot acquire from an empty query pool")
    if strategy == "random":
        return rng.choice(ordered)
    indices = np.asarray([model.qi[query] for query in ordered], dtype=np.intp)
    if strategy == "query-entropy":
        background = expit(model.mu + model.query_bias[indices])
        scores = np.asarray([_entropy(float(value)) for value in background])
    elif strategy == "active-latent":
        bias, vector = ((0.0, np.zeros(rank)) if not revealed else
                        fit_target(model, revealed, rank, max_iterations=max_iterations))
        logits = model.mu + model.query_bias[indices] + bias + model.query_factors[indices] @ vector
        probabilities = expit(logits)
        design = np.column_stack((np.ones(len(indices)), model.query_factors[indices]))
        if revealed:
            revealed_indices = np.asarray([model.qi[query] for _, query, _ in revealed], dtype=np.intp)
            revealed_design = np.column_stack((np.ones(len(revealed)),
                                               model.query_factors[revealed_indices]))
            revealed_logits = model.mu + model.query_bias[revealed_indices] + bias + revealed_design[:, 1:] @ vector
            weights = expit(revealed_logits) * (1 - expit(revealed_logits))
            hessian = revealed_design.T @ (weights[:, None] * revealed_design)
        else:
            hessian = np.zeros((rank + 1, rank + 1))
        hessian += model.regularization * np.eye(rank + 1)
        covariance = np.linalg.pinv(hessian)
        scores = np.empty(len(ordered))
        for position, row in enumerate(design):
            remaining = np.delete(design, position, axis=0)
            influence = remaining @ covariance @ row if len(remaining) else np.zeros(1)
            scores[position] = probabilities[position] * (1 - probabilities[position]) * float(influence @ influence) / max(1, len(remaining))
    else:
        raise ValueError(f"unknown acquisition strategy: {strategy}")
    # np.argmax is deterministic and ordered query IDs provide deterministic ties.
    return ordered[int(np.argmax(scores))]


@dataclass(frozen=True)
class ActiveEndpointAcquisitionResult:
    run_id: int
    report_path: Path
    json_path: Path


class ActiveEndpointAcquisitionExperiment:
    def __init__(self, db: Database) -> None:
        self.db = db

    def run(self, checkpoints: Sequence[int] = (0, 1, 2, 3, 5, 8, 10, 15, 20),
            min_word_support: int = 30, trials_per_word: int = 3, seed: int = 42,
            ranks: Sequence[int] = (1, 2, 3, 4, 6), max_words: int | None = None,
            regularization: float = .1, output: Path | None = None,
            min_query_observations: int = 5, progress: bool = False,
            target_fold_count: int = 5, max_iterations: int = 300,
            target_max_iterations: int = 100, reference_checkpoint: int = 20) -> ActiveEndpointAcquisitionResult:
        started = time.perf_counter()
        checkpoints = tuple(sorted(set(int(value) for value in checkpoints)))
        ranks = tuple(sorted(set(int(value) for value in ranks)))
        if not checkpoints or checkpoints[0] != 0 or any(value < 0 for value in checkpoints):
            raise ValueError("checkpoints must be nonnegative and include zero")
        if min_word_support <= max(checkpoints):
            raise ValueError("min-word-support must exceed the largest checkpoint")
        if reference_checkpoint not in checkpoints:
            raise ValueError("reference checkpoint must be included in checkpoints")
        if trials_per_word < 1 or not ranks or target_fold_count < 1:
            raise ValueError("trials, ranks, and target-folds must be positive")
        if max_words is not None and max_words < 1:
            raise ValueError("max-words must be positive")
        config = {"checkpoints": list(checkpoints), "min_word_support": min_word_support,
                  "trials_per_word": trials_per_word, "seed": seed, "ranks": list(ranks),
                  "max_words": max_words, "regularization": regularization,
                  "min_query_observations": min_query_observations, "target_folds": target_fold_count,
                  "max_iterations": max_iterations, "target_max_iterations": target_max_iterations,
                  "reference_checkpoint": reference_checkpoint, "strategies": list(STRATEGIES),
                  "active_latent_score": ACTIVE_SCORE, "component": "largest"}
        with self.db.transaction():
            cursor = self.db.connection.execute(
                """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,config_json,report_path)
                   VALUES ('active-endpoint-acquisition',?,?,?,?,?,?)""",
                (seed, len(ranks), max(checkpoints), "none", json.dumps(config, sort_keys=True),
                 str(output) if output else None))
            run_id = int(cursor.lastrowid)
        bar = None
        try:
            dataset = LatentHoldoutExperiment(self.db)._load_canonical(
                2, min_query_observations, include_unpruned_stats=False)
            cells = dataset["cells"]
            by_word: dict[int, list[Cell]] = {}
            for cell in cells:
                by_word.setdefault(cell[0], []).append(cell)
            eligible_count = sum(len(row) >= min_word_support for row in by_word.values())
            eligible = sorted(word for word, row in by_word.items() if len(row) >= min_word_support)
            random.Random(seed).shuffle(eligible)
            if max_words is not None:
                eligible = eligible[:max_words]
            folds = target_folds(eligible, target_fold_count, seed)
            fit_count = len(folds) * len(ranks)
            bar = tqdm(total=fit_count, desc="Background fits", unit="fit",
                       disable=not progress, dynamic_ncols=True)
            rows: list[dict] = []
            folds_report: list[dict] = []
            fit_seconds = acquisition_seconds = 0.0
            for fold_index, fold_words in enumerate(folds):
                held_words = set(fold_words)
                background = [cell for cell in cells if cell[0] not in held_words]
                diagnostic = {"fold": fold_index, "target_words": fold_words,
                              "background_cells": len(background),
                              "background_words": len({cell[0] for cell in background}),
                              "background_queries": len({cell[1] for cell in background}),
                              "targets_losing_query_support": [], "evaluated_targets": []}
                for rank in ranks:
                    fit_started = time.perf_counter()
                    model = BiasLatentModel(rank, regularization=regularization, epochs=max_iterations,
                        seed=seed * 1000003 + fold_index * 101 + rank).fit(background)
                    fit_seconds += time.perf_counter() - fit_started
                    bar.update(1)
                    acquisition_bar = tqdm(total=len(fold_words) * trials_per_word * len(STRATEGIES),
                        desc=f"Acquisition curves F{fold_index} R{rank}", unit="curve", leave=False,
                        disable=not progress, dynamic_ncols=True)
                    frozen = (model.mu, model.query_bias.copy(), model.query_factors.copy())
                    for word in fold_words:
                        pool = [cell for cell in by_word[word] if cell[1] in model.qi]
                        lost = len(by_word[word]) - len(pool)
                        if lost and not any(item["word_id"] == word
                                            for item in diagnostic["targets_losing_query_support"]):
                            diagnostic["targets_losing_query_support"].append(
                                {"word_id": word, "lost_queries": lost, "usable_queries": len(pool)})
                        if len(pool) <= max(checkpoints):
                            continue
                        if word not in diagnostic["evaluated_targets"]:
                            diagnostic["evaluated_targets"].append(word)
                        labels = {query: label for _, query, label in pool}
                        all_queries = sorted(labels)
                        for trial in range(trials_per_word):
                            for strategy in STRATEGIES:
                                rng = random.Random(seed * 10000019 + word * 1009 + rank * 31 + trial)
                                revealed: list[Cell] = []
                                remaining = set(all_queries)
                                acquisition_started = time.perf_counter()
                                for step in range(max(checkpoints) + 1):
                                    if step in checkpoints:
                                        bias, vector = ((0.0, np.zeros(rank)) if not revealed else
                                            fit_target(model, revealed, rank,
                                                       max_iterations=target_max_iterations))
                                        hidden_queries = sorted(remaining)
                                        indices = np.asarray([model.qi[q] for q in hidden_queries], dtype=np.intp)
                                        probabilities = expit(model.mu + model.query_bias[indices] + bias +
                                                               model.query_factors[indices] @ vector)
                                        truth = np.asarray([labels[q] for q in hidden_queries], dtype=np.int8)
                                        rows.append({"word_id": word, "fold": fold_index, "rank": rank,
                                            "strategy": strategy, "trial": trial, "checkpoint": step,
                                            "revealed": len(revealed), "hidden_cells": len(hidden_queries),
                                            "metrics": metrics(truth, probabilities)})
                                    if step == max(checkpoints):
                                        break
                                    selected = choose_query(strategy, model, sorted(remaining), revealed,
                                                            rank, rng, target_max_iterations)
                                    remaining.remove(selected)
                                    revealed.append((word, selected, labels[selected]))
                                acquisition_seconds += time.perf_counter() - acquisition_started
                                acquisition_bar.update(1)
                                acquisition_bar.set_postfix(word=word, strategy=strategy,
                                                            trial=trial + 1, refresh=False)
                    assert model.mu == frozen[0]
                    assert np.array_equal(model.query_bias, frozen[1])
                    assert np.array_equal(model.query_factors, frozen[2])
                    acquisition_bar.close()
                diagnostic["evaluated_target_count"] = len(diagnostic["evaluated_targets"])
                folds_report.append(diagnostic)
            aggregates = self._aggregate(rows, ranks, checkpoints)
            references = self._references(aggregates, ranks, checkpoints, reference_checkpoint)
            timing = {"background_fit_count": fit_count, "background_fit_seconds": fit_seconds,
                      "acquisition_and_adaptation_seconds": acquisition_seconds,
                      "total_wall_seconds": time.perf_counter() - started}
            payload = {"report_format_version": 1, "run_id": run_id, "configuration": config,
                "graph": dataset["graph"], "uncertain_excluded": dataset["uncertain"],
                "eligible_word_count": eligible_count,
                "evaluated_word_count": len({row["word_id"] for row in rows}),
                "fold_count": len(folds), "folds": folds_report, "timing": timing,
                "results": aggregates, "reference_quality": references, "warnings": []}
            report = output or (resource_path('data') / 'reports') / f"active-endpoint-acquisition-run-{run_id}.txt"
            report.parent.mkdir(parents=True, exist_ok=True)
            json_path = report.with_suffix(".json")
            report.write_text(self._render(payload), encoding="utf-8")
            json_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
            self.db.connection.execute(
                "UPDATE experiment_runs SET status='complete',report_path=?,completed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                (str(report), run_id))
            self.db.connection.commit()
            return ActiveEndpointAcquisitionResult(run_id, report, json_path)
        except BaseException:
            self.db.connection.execute("UPDATE experiment_runs SET status='failed' WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            if bar is not None:
                bar.close()

    @staticmethod
    def _aggregate(rows: Sequence[dict], ranks: Sequence[int], checkpoints: Sequence[int]) -> list[dict]:
        output = []
        for rank in ranks:
            for checkpoint in checkpoints:
                grouped = {strategy: [row for row in rows if row["rank"] == rank and
                                      row["checkpoint"] == checkpoint and row["strategy"] == strategy]
                           for strategy in STRATEGIES}
                item = {"rank": rank, "checkpoint": checkpoint, "strategies": {}}
                for strategy, group in grouped.items():
                    item["strategies"][strategy] = {
                        "words": len({row["word_id"] for row in group}), "trials": len(group),
                        "revealed_judgments": sum(row["revealed"] for row in group),
                        "hidden_cells": sum(row["hidden_cells"] for row in group),
                        **{metric: _distribution([row["metrics"][metric] for row in group])
                           for metric in ("balanced_accuracy", "log_loss", "brier", "roc_auc")}}
                active = item["strategies"]["active-latent"]
                item["active_latent_gains"] = {}
                for baseline in ("random", "query-entropy"):
                    other = item["strategies"][baseline]
                    item["active_latent_gains"][baseline] = {
                        "balanced_accuracy": active["balanced_accuracy"]["mean"] - other["balanced_accuracy"]["mean"],
                        "log_loss": other["log_loss"]["mean"] - active["log_loss"]["mean"]}
                output.append(item)
        return output

    @staticmethod
    def _references(results: Sequence[dict], ranks: Sequence[int], checkpoints: Sequence[int], reference: int) -> list[dict]:
        output = []
        for rank in ranks:
            reference_row = next(row for row in results if row["rank"] == rank and row["checkpoint"] == reference)
            random_reference = reference_row["strategies"]["random"]
            item = {"rank": rank, "random_reference_checkpoint": reference,
                    "reference_log_loss": random_reference["log_loss"]["mean"],
                    "reference_balanced_accuracy": random_reference["balanced_accuracy"]["mean"],
                    "strategies": {}}
            for strategy in STRATEGIES:
                curve = [row for row in results if row["rank"] == rank]
                loss_k = next((row["checkpoint"] for row in curve
                    if row["strategies"][strategy]["log_loss"]["mean"] <= item["reference_log_loss"]), None)
                balanced_k = next((row["checkpoint"] for row in curve
                    if row["strategies"][strategy]["balanced_accuracy"]["mean"] >= item["reference_balanced_accuracy"]), None)
                item["strategies"][strategy] = {"log_loss_match_checkpoint": loss_k,
                                                 "balanced_accuracy_match_checkpoint": balanced_k}
            output.append(item)
        return output

    @staticmethod
    def _render(payload: dict) -> str:
        lines = [f"ACTIVE ENDPOINT ACQUISITION {payload['run_id']}",
                 f"configuration: {json.dumps(payload['configuration'], sort_keys=True)}",
                 f"active-latent score: {ACTIVE_SCORE}",
                 f"eligible words: {payload['eligible_word_count']}  evaluated: {payload['evaluated_word_count']}  uncertain excluded: {payload['uncertain_excluded']}",
                 f"timing: {payload['timing']}", ""]
        for rank in payload["configuration"]["ranks"]:
            lines += [f"RANK {rank}", "k  strategy       words trials hidden  bal_acc log_loss brier   auc"]
            for row in (row for row in payload["results"] if row["rank"] == rank):
                for strategy in STRATEGIES:
                    data = row["strategies"][strategy]
                    value = lambda metric: "n/a" if data[metric] is None else f"{data[metric]['mean']:.4f}"
                    lines.append(f"{row['checkpoint']:<2} {strategy:<14} {data['words']:<5} {data['trials']:<6} "
                                 f"{data['hidden_cells']:<7} {value('balanced_accuracy'):<7} {value('log_loss'):<8} {value('brier'):<7} {value('roc_auc')}")
                lines.append(f"   active gains: {row['active_latent_gains']}")
            reference = next(item for item in payload["reference_quality"] if item["rank"] == rank)
            lines += [f"RANDOM@{reference['random_reference_checkpoint']} REFERENCE: {reference}", ""]
        return "\n".join(lines) + "\n"
