import json
import random

import numpy as np

from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.evaluation.active_endpoint_acquisition import (
    STRATEGIES, ActiveEndpointAcquisitionExperiment, choose_query)
from dumbmachine_learning.evaluation.latent_holdout import BiasLatentModel
from dumbmachine_learning.models import Judgment


def _graph(db, size=6):
    CorpusIngester(db).ingest_documents(
        [(f"active-{i}", f"Active{i} moves item{i}.") for i in range(size)])
    words = [db.add_word(f"active-word-{i}") for i in range(size)]
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT ?", (size,))]
    for wi, word in enumerate(words):
        for qi, query in enumerate(queries):
            label = Judgment.VALID if (wi < size // 2) == (qi < size // 2) else Judgment.INVALID
            db.store_observation(query, word, label, "fake")
    db.store_observation(queries[0], db.add_word("active-uncertain"), Judgment.UNCERTAIN, "fake")
    return words, queries


def test_acquisition_selection_is_deterministic_label_blind_and_removes_choices():
    cells = [(word, query, int((word < 3) == (query < 3)))
             for word in range(6) for query in range(6)]
    model = BiasLatentModel(2, epochs=80, seed=3).fit(cells)
    candidates = list(range(6))
    for strategy in STRATEGIES:
        first = choose_query(strategy, model, candidates, [], 2, random.Random(11))
        second = choose_query(strategy, model, candidates, [], 2, random.Random(11))
        assert first == second
        candidates_after = [query for query in candidates if query != first]
        assert first not in candidates_after and len(candidates_after) == 5
    # Hidden labels are not an input: changing them elsewhere cannot affect selection.
    assert choose_query("active-latent", model, candidates, [], 2, random.Random(1)) == \
           choose_query("active-latent", model, candidates, [], 2, random.Random(99))


def test_active_experiment_is_leakage_safe_reproducible_and_compact(db, tmp_path, monkeypatch):
    words, _ = _graph(db)
    backgrounds = []
    original = BiasLatentModel.fit
    def recording_fit(self, cells):
        backgrounds.append({word for word, _, _ in cells})
        return original(self, cells)
    monkeypatch.setattr(BiasLatentModel, "fit", recording_fit)
    experiment = ActiveEndpointAcquisitionExperiment(db)
    first = experiment.run((0, 1, 2), 4, 2, 17, (1,), 2,
        output=tmp_path / "active-first.txt", min_query_observations=2,
        target_fold_count=2, max_iterations=60, reference_checkpoint=2)
    second = experiment.run((0, 1, 2), 4, 2, 17, (1,), 2,
        output=tmp_path / "active-second.txt", min_query_observations=2,
        target_fold_count=2, max_iterations=60, reference_checkpoint=2)
    a, b = (json.loads(path.read_text()) for path in (first.json_path, second.json_path))
    assert a["uncertain_excluded"] == 1
    assert a["results"] == b["results"]
    assert a["reference_quality"] == b["reference_quality"]
    assert a["fold_count"] == 2 and a["timing"]["background_fit_count"] == 2
    for fold, background in zip(a["folds"], backgrounds[:2]):
        assert set(fold["target_words"]).isdisjoint(background)
        assert "targets_losing_query_support" in fold
    assert "rows" not in a  # reports contain aggregates, not per-cell dumps
    assert all(set(row["strategies"]) == set(STRATEGIES) for row in a["results"])
    assert first.json_path.stat().st_size < 100_000
    assert set(words) >= {word for fold in a["folds"] for word in fold["evaluated_targets"]}


def test_target_background_parameters_stay_frozen_during_selection():
    cells = [(word, query, int((word + query) % 3 == 0))
             for word in range(7) for query in range(7)]
    model = BiasLatentModel(2, epochs=50, seed=8).fit(cells)
    frozen = (model.mu, model.query_bias.copy(), model.query_factors.copy())
    revealed = [(99, 0, 1), (99, 1, 0)]
    choose_query("active-latent", model, [2, 3, 4, 5], revealed, 2, random.Random(4))
    assert model.mu == frozen[0]
    np.testing.assert_array_equal(model.query_bias, frozen[1])
    np.testing.assert_array_equal(model.query_factors, frozen[2])
