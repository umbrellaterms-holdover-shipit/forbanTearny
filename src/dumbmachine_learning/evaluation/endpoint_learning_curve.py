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
from scipy.optimize import minimize
from scipy.special import expit
from tqdm import tqdm

from ..db.database import Database
from .latent_holdout import BiasLatentModel, Cell, LatentHoldoutExperiment, metrics


MODELS = ("global", "query-only", "target-bias-only", "latent")


def reveal_split(cells: Sequence[Cell], k: int, seed: int) -> tuple[list[Cell], list[Cell]]:
    """Deterministically reveal k cells, leaving at least one cell hidden."""
    if k < 1 or k >= len(cells):
        raise ValueError("support level must be positive and smaller than target support")
    ordered = sorted(cells, key=lambda cell: (cell[1], cell[0], cell[2]))
    random.Random(seed).shuffle(ordered)
    return ordered[:k], ordered[k:]


def _sigmoid(value: float) -> float:
    return float(expit(value))


def target_folds(words: Sequence[int], count: int, seed: int) -> list[list[int]]:
    """Return a deterministic, balanced word-level cross-fitting partition."""
    if count < 1:
        raise ValueError("target-folds must be positive")
    ordered = sorted(set(words))
    random.Random(seed).shuffle(ordered)
    folds = min(count, len(ordered))
    return [ordered[index::folds] for index in range(folds)] if folds else []


def fit_target(model: BiasLatentModel, revealed: Sequence[Cell], rank: int,
               bias_only: bool = False, max_iterations: int = 100) -> tuple[float, np.ndarray]:
    """Fit only new-row parameters; the supplied background model is never mutated."""
    dimensions = 0 if bias_only else rank
    query_index = np.fromiter((model.qi[query] for _, query, _ in revealed), dtype=np.intp)
    labels = np.fromiter((label for _, _, label in revealed), dtype=np.float64)
    offsets = model.mu + model.query_bias[query_index]
    design = model.query_factors[query_index, :dimensions]

    def objective(values):
        logits = offsets + values[0]
        if dimensions:
            logits = logits + design @ values[1:]
        error = expit(logits) - labels
        penalty = .5 * model.regularization * float(values @ values)
        gradient = np.empty_like(values)
        gradient[0] = error.sum() + model.regularization * values[0]
        if dimensions:
            gradient[1:] = design.T @ error + model.regularization * values[1:]
        loss = np.logaddexp(0.0, logits).sum() - labels @ logits + penalty
        return float(loss), gradient

    result = minimize(objective, np.zeros(1 + dimensions), method="L-BFGS-B", jac=True,
                      options={"maxiter": max_iterations, "ftol": 1e-10, "gtol": 1e-6})
    return float(result.x[0]), np.asarray(result.x[1:], dtype=np.float64)


def predict_target(model: BiasLatentModel, query: int, bias: float,
                   factors: Sequence[float]) -> float:
    j = model.qi[query]
    return _sigmoid(model.mu + model.query_bias[j] + bias +
                    np.asarray(factors) @ model.query_factors[j, :len(factors)])


def fit_query_endpoint(model: BiasLatentModel, revealed: Sequence[Cell], rank: int,
                       bias_only: bool = False, max_iterations: int = 100) -> tuple[float, np.ndarray]:
    """Transpose of fit_target: fit one query against frozen word parameters."""
    dimensions = 0 if bias_only else rank
    word_index = np.fromiter((model.wi[word] for word, _, _ in revealed), dtype=np.intp)
    labels = np.fromiter((label for _, _, label in revealed), dtype=np.float64)
    offsets = model.mu + model.word_bias[word_index]
    design = model.word_factors[word_index, :dimensions]

    def objective(values):
        logits = offsets + values[0] + (design @ values[1:] if dimensions else 0.0)
        error = expit(logits) - labels
        gradient = np.empty_like(values)
        gradient[0] = error.sum() + model.regularization * values[0]
        if dimensions:
            gradient[1:] = design.T @ error + model.regularization * values[1:]
        loss = np.logaddexp(0.0, logits).sum() - labels @ logits
        loss += .5 * model.regularization * float(values @ values)
        return float(loss), gradient

    result = minimize(objective, np.zeros(1 + dimensions), method="L-BFGS-B", jac=True,
                      options={"maxiter": max_iterations, "ftol": 1e-10, "gtol": 1e-6})
    return float(result.x[0]), np.asarray(result.x[1:], dtype=np.float64)


def predict_query_endpoint(model: BiasLatentModel, word: int, bias: float,
                           factors: Sequence[float]) -> float:
    i = model.wi[word]
    return _sigmoid(model.mu + model.word_bias[i] + bias +
                    np.asarray(factors) @ model.word_factors[i, :len(factors)])


def _distribution(values: Sequence[float | None]) -> dict | None:
    clean = [float(value) for value in values if value is not None]
    if not clean:
        return None
    ordered = sorted(clean)
    def quantile(fraction: float) -> float:
        position = (len(ordered) - 1) * fraction
        low, high = math.floor(position), math.ceil(position)
        return ordered[low] if low == high else ordered[low] + (ordered[high] - ordered[low]) * (position - low)
    return {"mean": statistics.mean(clean), "median": statistics.median(clean),
            "stddev": statistics.stdev(clean) if len(clean) > 1 else 0.0,
            "q1": quantile(.25), "q3": quantile(.75), "defined": len(clean)}


@dataclass(frozen=True)
class EndpointLearningCurveResult:
    run_id: int
    report_path: Path
    json_path: Path


class EndpointLearningCurveExperiment:
    def __init__(self, db: Database) -> None:
        self.db = db

    def run(self, support_levels: Sequence[int] = (2, 5, 10, 15, 20, 25, 30, 40),
            min_word_support: int = 50, trials_per_word: int = 5, seed: int = 42,
            ranks: Sequence[int] = (1, 2, 3, 4, 6), max_words: int | None = None,
            regularization: float = .1, output: Path | None = None,
            min_query_observations: int = 5, progress: bool = False,
            target_fold_count: int = 5, max_iterations: int = 300,
            target_max_iterations: int = 100) -> EndpointLearningCurveResult:
        wall_started = time.perf_counter()
        levels = tuple(sorted(set(int(k) for k in support_levels)))
        ranks = tuple(sorted(set(int(rank) for rank in ranks)))
        if not levels or any(k < 1 for k in levels):
            raise ValueError("support levels must be positive")
        if min_word_support <= max(levels):
            raise ValueError("min-word-support must exceed the largest support level")
        if trials_per_word < 1 or not ranks or any(rank < 1 for rank in ranks):
            raise ValueError("trials and ranks must be positive")
        if max_words is not None and max_words < 1:
            raise ValueError("max-words must be positive")
        if target_fold_count < 1 or max_iterations < 1 or target_max_iterations < 1:
            raise ValueError("fold and iteration counts must be positive")
        config = {"support_levels": list(levels), "min_word_support": min_word_support,
                  "trials_per_word": trials_per_word, "seed": seed, "ranks": list(ranks),
                  "max_words": max_words, "regularization": regularization,
                  "min_query_observations": min_query_observations, "component": "largest",
                  "target_folds": target_fold_count, "max_iterations": max_iterations,
                  "target_max_iterations": target_max_iterations}
        with self.db.transaction():
            cursor = self.db.connection.execute(
                """INSERT INTO experiment_runs(kind,seed,query_count,steps_per_query,oracle,config_json,report_path)
                   VALUES ('endpoint-learning-curve',?,?,?,?,?,?)""",
                (seed, len(ranks), trials_per_word, "none", json.dumps(config, sort_keys=True),
                 str(output) if output else None))
            run_id = int(cursor.lastrowid)
        bar = None
        try:
            preprocessing_started = time.perf_counter()
            dataset = LatentHoldoutExperiment(self.db)._load_canonical(
                2, min_query_observations, include_unpruned_stats=False)
            cells = dataset["cells"]
            by_word: dict[int, list[Cell]] = {}
            for cell in cells:
                by_word.setdefault(cell[0], []).append(cell)
            eligible = sorted(word for word, row in by_word.items() if len(row) >= min_word_support)
            random.Random(seed).shuffle(eligible)
            if max_words is not None:
                eligible = eligible[:max_words]
            preprocessing_seconds = time.perf_counter() - preprocessing_started
            fold_started = time.perf_counter()
            folds = target_folds(eligible, target_fold_count, seed)
            fold_construction_seconds = time.perf_counter() - fold_started
            background_fit_count = len(folds) * len(ranks)
            bar = tqdm(total=background_fit_count, desc="Background fits", unit="fit",
                       disable=not progress, dynamic_ncols=True)
            trials: list[dict] = []
            warnings: list[str] = []
            fold_diagnostics: list[dict] = []
            background_fit_seconds = 0.0
            target_adaptation_seconds = 0.0
            target_adaptation_count = 0
            for fold_index, fold_words in enumerate(folds):
                held_words = set(fold_words)
                background = [cell for cell in cells if cell[0] not in held_words]
                background_words = {cell[0] for cell in background}
                background_queries = {cell[1] for cell in background}
                diagnostic = {"fold": fold_index, "target_words": fold_words,
                              "target_word_count": len(fold_words),
                              "background_cells": len(background),
                              "background_words": len(background_words),
                              "background_queries": len(background_queries),
                              "targets_losing_query_support": [], "evaluated_targets": []}
                for rank in ranks:
                    fit_started = time.perf_counter()
                    model = BiasLatentModel(rank, regularization=regularization,
                                            epochs=max_iterations,
                                            seed=seed * 1000003 + fold_index * 101 + rank).fit(background)
                    background_fit_seconds += time.perf_counter() - fit_started
                    bar.update(1)
                    adaptation_bar = tqdm(total=len(fold_words) * trials_per_word * len(levels) * 2,
                        desc=f"Target adaptations F{fold_index} R{rank}", unit="fit", leave=False,
                        disable=not progress, dynamic_ncols=True)
                    global_p = (sum(cell[2] for cell in background) + 1) / (len(background) + 2)
                    frozen_mu = model.mu
                    frozen_bias = model.query_bias.copy()
                    frozen_factors = model.query_factors.copy()
                    for word in fold_words:
                        usable = [cell for cell in by_word[word] if cell[1] in model.qi]
                        lost = len(by_word[word]) - len(usable)
                        if lost and not any(item["word_id"] == word for item in diagnostic["targets_losing_query_support"]):
                            diagnostic["targets_losing_query_support"].append(
                                {"word_id": word, "lost_queries": lost, "usable_queries": len(usable)})
                        if len(usable) <= max(levels):
                            warnings.append(f"word {word} in fold {fold_index} has only {len(usable)} usable cells")
                            continue
                        if word not in diagnostic["evaluated_targets"]:
                            diagnostic["evaluated_targets"].append(word)
                        for trial_index in range(trials_per_word):
                            trial_seed = seed * 10000019 + word * 1009 + trial_index
                            shuffled = sorted(usable, key=lambda cell: cell[1])
                            random.Random(trial_seed).shuffle(shuffled)
                            for k in levels:
                                revealed, hidden = shuffled[:k], shuffled[k:]
                                adaptation_started = time.perf_counter()
                                target_bias, _ = fit_target(model, revealed, rank, bias_only=True,
                                                           max_iterations=target_max_iterations)
                                latent_bias, latent_factors = fit_target(
                                    model, revealed, rank, max_iterations=target_max_iterations)
                                target_adaptation_seconds += time.perf_counter() - adaptation_started
                                target_adaptation_count += 2
                                adaptation_bar.update(2)
                                adaptation_bar.set_postfix(word=word, trial=trial_index + 1, k=k,
                                                           refresh=False)
                                hidden_queries = np.fromiter((model.qi[q] for _, q, _ in hidden), dtype=np.intp)
                                truth = np.fromiter((label for _, _, label in hidden), dtype=np.int8)
                                query_logits = model.mu + model.query_bias[hidden_queries]
                                predictions = {
                                    "global": np.full(len(hidden), global_p),
                                    "query-only": expit(query_logits),
                                    "target-bias-only": expit(query_logits + target_bias),
                                    "latent": expit(query_logits + latent_bias +
                                        model.query_factors[hidden_queries] @ latent_factors),
                                }
                                assert model.mu == frozen_mu
                                assert np.array_equal(model.query_bias, frozen_bias)
                                assert np.array_equal(model.query_factors, frozen_factors)
                                trials.append({"word_id": word, "fold": fold_index,
                                    "rank": rank, "k": k, "trial": trial_index,
                                    "revealed_cells": len(revealed), "hidden_cells": len(hidden),
                                    "hidden_valid": int(truth.sum()),
                                    "metrics": {name: metrics(truth, values)
                                                for name, values in predictions.items()}})
                    adaptation_bar.close()
                diagnostic["evaluated_target_count"] = len(diagnostic["evaluated_targets"])
                fold_diagnostics.append(diagnostic)
            evaluation_started = time.perf_counter()
            timing = {"preprocessing_seconds": preprocessing_seconds,
                      "fold_construction_seconds": fold_construction_seconds,
                      "background_fit_count": background_fit_count,
                      "background_fit_seconds": background_fit_seconds,
                      "mean_seconds_per_background_fit": background_fit_seconds / background_fit_count if background_fit_count else 0.0,
                      "target_adaptation_count": target_adaptation_count,
                      "target_adaptation_seconds": target_adaptation_seconds,
                      "mean_milliseconds_per_target_adaptation": 1000 * target_adaptation_seconds / target_adaptation_count if target_adaptation_count else 0.0}
            payload = {"report_format_version": 1, "run_id": run_id, "configuration": config,
                "graph": dataset["graph"], "uncertain_excluded": dataset["uncertain"],
                "eligible_word_count": len([w for w, row in by_word.items() if len(row) >= min_word_support]),
                "evaluated_word_count": len({item["word_id"] for item in trials}),
                "fold_count": len(folds), "folds": fold_diagnostics, "timing": timing,
                "results": self._aggregate(trials, ranks, levels),
                "per_word": self._per_word(trials), "warnings": sorted(set(warnings))}
            report = output or (resource_path('data') / 'reports') / f"endpoint-learning-curve-run-{run_id}.txt"
            report.parent.mkdir(parents=True, exist_ok=True)
            json_path = report.with_suffix(".json")
            timing["evaluation_and_report_seconds"] = time.perf_counter() - evaluation_started
            timing["total_wall_seconds"] = time.perf_counter() - wall_started
            report.write_text(self._render(payload), encoding="utf-8")
            json_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
            self.db.connection.execute(
                "UPDATE experiment_runs SET status='complete',report_path=?,completed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                (str(report), run_id))
            self.db.connection.commit()
            return EndpointLearningCurveResult(run_id, report, json_path)
        except BaseException:
            self.db.connection.execute("UPDATE experiment_runs SET status='failed' WHERE id=?", (run_id,))
            self.db.connection.commit()
            raise
        finally:
            if bar is not None:
                bar.close()

    @staticmethod
    def _aggregate(trials: Sequence[dict], ranks: Sequence[int], levels: Sequence[int]) -> list[dict]:
        output = []
        previous: dict[tuple[int, str], dict] = {}
        for rank in ranks:
            for k in levels:
                group = [item for item in trials if item["rank"] == rank and item["k"] == k]
                row = {"rank": rank, "k": k, "words": len({item["word_id"] for item in group}),
                       "reveal_trials": len(group), "hidden_cells": sum(item["hidden_cells"] for item in group),
                       "mean_hidden_valid_rate": (sum(item["hidden_valid"] for item in group) /
                                                  sum(item["hidden_cells"] for item in group)) if group else None,
                       "models": {}}
                if not group:
                    output.append(row)
                    continue
                for name in MODELS:
                    summary = {metric: _distribution([item["metrics"][name][metric] for item in group])
                               for metric in ("accuracy", "balanced_accuracy", "log_loss", "brier", "roc_auc")}
                    thresholds = {"balanced_accuracy_gte_0.65": 0.0, "balanced_accuracy_gte_0.70": 0.0,
                                  "log_loss_lte_query_only": 0.0}
                    if group:
                        thresholds["balanced_accuracy_gte_0.65"] = sum(
                            (item["metrics"][name]["balanced_accuracy"] or -1) >= .65 for item in group) / len(group)
                        thresholds["balanced_accuracy_gte_0.70"] = sum(
                            (item["metrics"][name]["balanced_accuracy"] or -1) >= .70 for item in group) / len(group)
                        thresholds["log_loss_lte_query_only"] = sum(
                            item["metrics"][name]["log_loss"] <= item["metrics"]["query-only"]["log_loss"]
                            for item in group) / len(group)
                    summary["quality_threshold_fractions"] = thresholds
                    prior = previous.get((rank, name))
                    summary["marginal_from_previous_k"] = None if prior is None else {
                        "from_k": prior["k"],
                        "balanced_accuracy_gain": summary["balanced_accuracy"]["mean"] - prior["balanced_accuracy"]["mean"],
                        "log_loss_improvement": prior["log_loss"]["mean"] - summary["log_loss"]["mean"],
                        "brier_improvement": prior["brier"]["mean"] - summary["brier"]["mean"]}
                    previous[(rank, name)] = {"k": k, **summary}
                    row["models"][name] = summary
                latent = row["models"]["latent"]
                row["latent_comparisons"] = {name: {
                    "balanced_accuracy_gain": latent["balanced_accuracy"]["mean"] - row["models"][name]["balanced_accuracy"]["mean"],
                    "log_loss_improvement": row["models"][name]["log_loss"]["mean"] - latent["log_loss"]["mean"]}
                    for name in ("query-only", "target-bias-only")}
                output.append(row)
        return output

    @staticmethod
    def _per_word(trials: Sequence[dict]) -> list[dict]:
        rows = []
        for word in sorted({item["word_id"] for item in trials}):
            for rank in sorted({item["rank"] for item in trials if item["word_id"] == word}):
                group = [item for item in trials if item["word_id"] == word and item["rank"] == rank]
                by_k = {k: statistics.mean(item["metrics"]["latent"]["log_loss"]
                                           for item in group if item["k"] == k)
                        for k in sorted({item["k"] for item in group})}
                best = min(by_k.values())
                required = next((k for k, value in by_k.items() if value <= best + .02), None)
                rows.append({"word_id": word, "rank": rank, "support": group[0]["revealed_cells"] + group[0]["hidden_cells"],
                             "latent_log_loss_by_k": by_k, "required_k_within_0.02_of_best": required})
        return rows

    @staticmethod
    def _render(payload: dict) -> str:
        config = payload["configuration"]
        lines = [f"ENDPOINT LEARNING CURVE {payload['run_id']}",
                 f"configuration: {json.dumps(config, sort_keys=True)}",
                 f"graph: {json.dumps(payload['graph'], sort_keys=True)}",
                 f"eligible words: {payload['eligible_word_count']}  evaluated: {payload['evaluated_word_count']}  uncertain excluded: {payload['uncertain_excluded']}", ""]
        lines += ["TIMING", *[f"{key}: {value}" for key, value in payload["timing"].items()], "",
                  f"TARGET FOLDS: {payload['fold_count']}"]
        for fold in payload["folds"]:
            lines.append(f"fold {fold['fold']}: targets={fold['target_word_count']} "
                         f"background_cells={fold['background_cells']} words={fold['background_words']} "
                         f"queries={fold['background_queries']} lost_support={len(fold['targets_losing_query_support'])} "
                         f"evaluated={fold['evaluated_target_count']}")
        lines.append("")
        for rank in config["ranks"]:
            lines += [f"RANK {rank}", "k  words trials hidden  model             bal_acc log_loss brier   auc"]
            for row in (item for item in payload["results"] if item["rank"] == rank):
                if not row["models"]:
                    lines.append(f"{row['k']:<2} no evaluable trials")
                    continue
                for name in MODELS:
                    model = row["models"][name]
                    fmt = lambda key: "n/a" if model[key] is None else f"{model[key]['mean']:.4f}"
                    lines.append(f"{row['k']:<2} {row['words']:<5} {row['reveal_trials']:<6} {row['hidden_cells']:<7} {name:<17} {fmt('balanced_accuracy'):<7} {fmt('log_loss'):<8} {fmt('brier'):<7} {fmt('roc_auc')}")
                lines.append(f"   latent gains: {row['latent_comparisons']}  marginal: {row['models']['latent']['marginal_from_previous_k']}")
            lines.append("")
        if payload["warnings"]:
            lines += ["WARNINGS", *payload["warnings"]]
        return "\n".join(lines) + "\n"
