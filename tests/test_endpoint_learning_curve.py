import json
import math
import random

import pytest
import numpy as np

from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.evaluation.endpoint_learning_curve import (
    EndpointLearningCurveExperiment, fit_target, predict_target, reveal_split, target_folds)
from dumbmachine_learning.evaluation.latent_holdout import BiasLatentModel, metrics
from dumbmachine_learning.models import Judgment


def _graph(db, size=6):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Endpoint{i} moves object{i}.") for i in range(size)])
    words = [db.add_word(f"endpoint-{i}") for i in range(size)]
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT ?", (size,))]
    for wi, word in enumerate(words):
        for qi, query in enumerate(queries):
            label = Judgment.VALID if (wi < size // 2) == (qi < size // 2) else Judgment.INVALID
            db.store_observation(query, word, label, "fake")
    db.store_observation(queries[0], db.add_word("uncertain-only"), Judgment.UNCERTAIN, "fake")
    return words, queries


def test_reveal_selection_is_deterministic_disjoint_and_bounded():
    cells = [(1, q, q % 2) for q in range(8)]
    assert reveal_split(cells, 3, 9) == reveal_split(cells, 3, 9)
    visible, hidden = reveal_split(cells, 3, 9)
    assert len(visible) == 3 and len(hidden) == 5
    assert set(visible).isdisjoint(hidden)
    with pytest.raises(ValueError):
        reveal_split(cells, 8, 9)


def test_target_fold_assignment_is_deterministic_balanced_and_capped():
    assert target_folds(range(7), 3, 42) == target_folds(range(7), 3, 42)
    folds = target_folds(range(7), 20, 42)
    assert len(folds) == 7
    assert sorted(word for fold in folds for word in fold) == list(range(7))


def test_target_fit_freezes_query_and_global_parameters():
    cells = [(w, q, int((w < 3) == (q < 3))) for w in range(6) for q in range(6)]
    model = BiasLatentModel(2, epochs=20, seed=4).fit(cells)
    frozen = (model.mu, list(model.query_bias), [list(row) for row in model.query_factors])
    fit_target(model, [(99, q, q < 3) for q in range(4)], 2)
    assert frozen[0] == model.mu
    np.testing.assert_array_equal(frozen[1], model.query_bias)
    np.testing.assert_array_equal(frozen[2], model.query_factors)


def test_target_adaptation_bias_only_and_latent_are_finite():
    cells = [(w, q, int((w < 4) == (q < 4))) for w in range(8) for q in range(8)]
    model = BiasLatentModel(2, epochs=100, seed=5).fit(cells)
    revealed = [(99, q, int(q < 4)) for q in range(6)]
    bias, empty = fit_target(model, revealed, 2, bias_only=True)
    latent_bias, vector = fit_target(model, revealed, 2)
    assert empty.size == 0 and vector.shape == (2,)
    assert all(math.isfinite(value) for value in (bias, latent_bias, *vector))
    assert 0 < predict_target(model, 0, latent_bias, vector) < 1


def test_endpoint_curve_excludes_target_row_and_uncertain_and_is_repeatable(db, tmp_path, monkeypatch):
    words, _ = _graph(db)
    seen_backgrounds = []
    original = BiasLatentModel.fit
    def recording_fit(self, cells):
        seen_backgrounds.append({word for word, _, _ in cells})
        return original(self, cells)
    monkeypatch.setattr(BiasLatentModel, "fit", recording_fit)
    experiment = EndpointLearningCurveExperiment(db)
    first = experiment.run((2, 3), 5, 2, 7, (1,), 2, output=tmp_path / "first.txt",
                           min_query_observations=2, target_fold_count=2)
    second = experiment.run((2, 3), 5, 2, 7, (1,), 2, output=tmp_path / "second.txt",
                            min_query_observations=2, target_fold_count=2)
    a = json.loads(first.json_path.read_text())
    b = json.loads(second.json_path.read_text())
    assert a["uncertain_excluded"] == 1
    assert a["results"] == b["results"] and a["per_word"] == b["per_word"]
    evaluated = {item["word_id"] for item in a["per_word"]}
    assert evaluated <= set(words)
    assert a["fold_count"] == 2
    first_run_backgrounds = seen_backgrounds[:a["timing"]["background_fit_count"]]
    for fold, background in zip(a["folds"], first_run_backgrounds):
        assert set(fold["target_words"]).isdisjoint(background)
        assert "targets_losing_query_support" in fold
    assert all("predictions" not in item for item in a["per_word"])
    assert first.json_path.stat().st_size < 100_000
    assert a["timing"]["background_fit_count"] == 2


def test_numerical_fitter_matches_or_improves_legacy_sgd_quality():
    cells = [(w, q, int((w < 5) == (q < 5))) for w in range(10) for q in range(10)]
    train = [cell for cell in cells if (cell[0] + cell[1]) % 4]
    held = [cell for cell in cells if not (cell[0] + cell[1]) % 4]

    # Compact copy of the former scalar SGD, retained as a comparison harness.
    rng = random.Random(3)
    wb, qb = [0.0] * 10, [0.0] * 10
    wf = [[rng.uniform(-.05, .05)] for _ in range(10)]
    qf = [[rng.uniform(-.05, .05)] for _ in range(10)]
    mu = 0.0
    order = list(train)
    for epoch in range(500):
        random.Random(f"3:{epoch}").shuffle(order)
        rate = .05 / (1 + epoch / 500)
        for w, q, label in order:
            probability = 1 / (1 + math.exp(-(mu + wb[w] + qb[q] + wf[w][0] * qf[q][0])))
            error = label - probability
            mu += rate * error / len(order)
            wb[w] += rate * (error - .02 * wb[w]); qb[q] += rate * (error - .02 * qb[q])
            left, right = wf[w][0], qf[q][0]
            wf[w][0] += rate * (error * right - .02 * left)
            qf[q][0] += rate * (error * left - .02 * right)
    legacy = [1 / (1 + math.exp(-(mu + wb[w] + qb[q] + wf[w][0] * qf[q][0]))) for w, q, _ in held]
    model = BiasLatentModel(1, regularization=.02, epochs=500, seed=3).fit(train)
    modern = [model.predict(w, q) for w, q, _ in held]
    truth = [label for _, _, label in held]
    old_metrics, new_metrics = metrics(truth, legacy), metrics(truth, modern)
    assert new_metrics["log_loss"] <= old_metrics["log_loss"] + .1
    assert new_metrics["brier"] <= old_metrics["brier"] + .05
    assert new_metrics["balanced_accuracy"] >= old_metrics["balanced_accuracy"] - .1


def test_single_class_auc_is_undefined():
    assert metrics([1, 1, 1], [.2, .8, .9])["roc_auc"] is None


def test_support_level_configuration_bounds(db):
    with pytest.raises(ValueError):
        EndpointLearningCurveExperiment(db).run((2, 5), min_word_support=5)
