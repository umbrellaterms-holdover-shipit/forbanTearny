import json

from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.evaluation.latent_holdout import (BiasLatentModel,
                                                            LatentHoldoutExperiment,
                                                            binary_entropy,
                                                            bipartite_components,
                                                            baseline_predictions,
                                                            iterative_supported_core,
                                                            metrics,
                                                            entropy_bin,
                                                            permissiveness_bin,
                                                            supported_holdout)
from dumbmachine_learning.models import Judgment


def make_probe_run(db, size=6):
    CorpusIngester(db).ingest_documents([
        (str(i), f"Subject{i} moves object{i}.") for i in range(size)
    ])
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT ?", (size,))]
    words = [db.add_word(f"latent-word-{i}") for i in range(size)]
    with db.transaction():
        cur = db.connection.execute(
            """INSERT INTO experiment_runs(kind,status,seed,query_count,steps_per_query,oracle,config_json)
               VALUES ('probe-sweep','complete',0,?,?, 'fake','{}')""", (size, size))
        run_id = int(cur.lastrowid)
        db.connection.executemany(
            "INSERT INTO experiment_run_queries(run_id,ordinal,query_id,planned_steps,status) VALUES (?,?,?,0,'complete')",
            ((run_id, i, query) for i, query in enumerate(queries, 1)))
        db.connection.executemany(
            """INSERT INTO experiment_run_words(run_id,ordinal,word_id,known_utility,exploration_value,
               reason,planned_queries,completed_queries,status) VALUES (?,?,?,0,0,'test',?,?, 'complete')""",
            ((run_id, i, word, size, size) for i, word in enumerate(words, 1)))
        db.connection.executemany(
            """INSERT INTO experiment_probe_pairs(run_id,word_ordinal,query_ordinal,word_id,query_id,status)
               VALUES (?,?,?,?,?,'complete')""",
            ((run_id, wi, qi, word, query) for wi, word in enumerate(words, 1)
             for qi, query in enumerate(queries, 1)))
    for i, word in enumerate(words):
        for j, query in enumerate(queries):
            judgment = Judgment.VALID if (i < size // 2) == (j < size // 2) else Judgment.INVALID
            db.store_observation(query, word, judgment, "fake")
    return run_id, words, queries


def test_supported_split_is_deterministic_disjoint_and_preserves_support():
    cells = [(w, q, (w + q) % 2) for w in range(6) for q in range(6)]
    first = supported_holdout(cells, 0.25, 42, min_support=3)
    second = supported_holdout(cells, 0.25, 42, min_support=3)
    assert first == second
    train, held = first
    assert not ({(w, q) for w, q, _ in train} & {(w, q) for w, q, _ in held})
    assert all(sum(cell[0] == w for cell in train) >= 3 for w, _, _ in held)
    assert all(sum(cell[1] == q for cell in train) >= 3 for _, q, _ in held)


def test_baselines_use_training_cells_only_and_metrics_handle_auc():
    train = [(1, 10, 1), (1, 11, 0), (2, 10, 1)]
    test = [(2, 11, 0)]
    predictions = baseline_predictions(train, test)
    assert predictions["global"] == [(2 + 1) / (3 + 2)]
    assert predictions["query-only"] == [(0 + 1) / (1 + 2)]
    result = metrics([1, 0], [0.9, 0.1])
    assert result["accuracy"] == result["balanced_accuracy"] == result["roc_auc"] == 1.0
    assert metrics([1, 1], [0.8, 0.7])["roc_auc"] is None


def test_latent_holdout_uses_persisted_data_and_writes_reproducible_report(db, tmp_path):
    source_run, _, _ = make_probe_run(db)
    experiment = LatentHoldoutExperiment(db)
    first = experiment.run([source_run], holdout=0.2, splits=2, seed=8, ranks=(1, 2),
                           output=tmp_path / "latent.txt", min_support=2)
    payload = json.loads(first.json_path.read_text(encoding="utf-8"))
    assert payload["report_format_version"] == 2
    assert payload["prediction_details_included"] is False
    assert payload["prediction_details"] == {"included": False, "path": None}
    assert "heldout_details" not in payload["sources"][0]["splits"][0]
    assert payload["sources"][0]["binary_observations"] == 36
    assert payload["sources"][0]["splits"][0]["heldout_cells"] > 0
    assert payload["sources"][0]["splits"][0]["metrics"]
    assert payload["sources"][0]["entropy_stratification"]
    assert payload["sources"][0]["query_diagnostics"]
    assert db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0] == 54  # 18 provenance + 36 fixture
    assert first.report_path.name == "latent.txt"
    assert "LATENT VS BIAS-ONLY" in first.report_path.read_text(encoding="utf-8")


def test_optional_prediction_details_are_separate_and_analytically_equivalent(db, tmp_path):
    source_run, _, _ = make_probe_run(db)
    experiment = LatentHoldoutExperiment(db)
    compact = experiment.run([source_run], holdout=0.2, splits=2, seed=18, ranks=(1,),
                             output=tmp_path / "compact.txt", min_support=2)
    detailed = experiment.run([source_run], holdout=0.2, splits=2, seed=18, ranks=(1,),
                              output=tmp_path / "detailed.txt", min_support=2,
                              include_prediction_details=True)
    compact_payload = json.loads(compact.json_path.read_text(encoding="utf-8"))
    detailed_payload = json.loads(detailed.json_path.read_text(encoding="utf-8"))
    assert detailed.details_path == tmp_path / "detailed-details.json"
    assert detailed.details_path.exists()
    details = json.loads(detailed.details_path.read_text(encoding="utf-8"))
    assert details["run_id"] == detailed.run_id
    held = details["sources"][0]["splits"][0]["heldout_details"]
    assert held and {"word_id", "query_id", "truth", "predictions"} <= held[0].keys()
    assert detailed_payload["prediction_details"] == {
        "included": True, "path": "detailed-details.json"
    }
    assert all("heldout_details" not in split
               for source in detailed_payload["sources"] for split in source["splits"])
    assert compact_payload["sources"] == detailed_payload["sources"]
    assert compact_payload["combined"] == detailed_payload["combined"]
    text = detailed.report_path.read_text(encoding="utf-8")
    assert "full held-out prediction details: detailed-details.json" in text
    assert "heldout_details" not in text


def test_rank_one_model_learns_interaction_unavailable_to_bias_only():
    cells = [(w, q, int((w < 4) == (q < 4))) for w in range(8) for q in range(8)]
    train, held = supported_holdout(cells, 0.25, 91, min_support=3)
    truth = [cell[2] for cell in held]
    bias = BiasLatentModel(0, regularization=0.02, epochs=500, seed=3).fit(train)
    latent = BiasLatentModel(1, regularization=0.02, epochs=500, seed=3).fit(train)
    bias_score = metrics(truth, [bias.predict(w, q) for w, q, _ in held])["log_loss"]
    latent_score = metrics(truth, [latent.predict(w, q) for w, q, _ in held])["log_loss"]
    assert latent_score < bias_score


def test_iterative_pruning_repeats_until_stable():
    # Removing q3 drops w2 below support; that then drops q2 below support.
    cells = [(1, 1, 1), (1, 2, 0), (2, 2, 1), (2, 3, 0), (3, 1, 1), (3, 3, 0)]
    assert iterative_supported_core(cells, 2, 2) == cells
    cascade = cells + [(4, 3, 1)]
    assert iterative_supported_core(cascade, 2, 3) == []


def test_components_identify_disconnected_sparse_graphs():
    cells = [(1, 10, 1), (2, 10, 0), (3, 20, 1), (3, 21, 0)]
    components = bipartite_components(cells)
    assert len(components) == 2
    assert sum(len(item["cells"]) for item in components) == 4


def test_canonical_mode_needs_no_run_and_accumulates_all_observations(db, tmp_path):
    _, words, queries = make_probe_run(db, size=6)
    experiment = LatentHoldoutExperiment(db)
    first = experiment.run(None, holdout=0.2, splits=1, seed=4, ranks=(1,),
                           output=tmp_path / "canonical.txt", min_support=1,
                           source="canonical", min_word_observations=2, min_query_observations=2)
    payload = json.loads(first.json_path.read_text(encoding="utf-8"))
    source = payload["sources"][0]
    assert payload["configuration"]["source"] == "canonical"
    assert 0 < source["graph"]["density"] < 1.0  # sparse/nonrectangular canonical component
    before = source["graph"]["binary_before_pruning"]
    extra = db.add_word("canonical-extra")
    for query in queries:
        db.store_observation(query, extra, Judgment.INVALID, "another-run")
    second = experiment.run(None, holdout=0.2, splits=1, seed=4, ranks=(1,),
                            output=tmp_path / "canonical-2.txt", min_support=1,
                            source="canonical", min_word_observations=2, min_query_observations=2)
    later = json.loads(second.json_path.read_text(encoding="utf-8"))["sources"][0]
    assert later["graph"]["binary_before_pruning"] == before + len(queries)
    assert later["binary_observations"] == source["binary_observations"] + len(queries)


def test_latent_holdout_progress_covers_loading_splits_and_report(db, tmp_path, monkeypatch):
    make_probe_run(db, size=6)
    captured = {"updates": 0, "stages": []}

    class FakeProgress:
        def __init__(self, **options):
            captured["options"] = options
        def set_postfix(self, **values):
            values.pop("refresh", None)
            captured["stages"].append(values["stage"])
        def update(self, amount):
            captured["updates"] += amount
        def close(self):
            captured["closed"] = True

    monkeypatch.setattr("dumbmachine_learning.evaluation.latent_holdout.tqdm", FakeProgress)
    LatentHoldoutExperiment(db).run(None, splits=2, ranks=(1,), min_support=1,
        min_word_observations=2, min_query_observations=2,
        output=tmp_path / "progress.txt", progress=True)
    assert captured["options"]["desc"] == "Latent holdout"
    assert captured["updates"] == captured["options"]["total"]
    assert "loading graph" in captured["stages"]
    assert "writing reports" in captured["stages"]
    assert captured["closed"] is True


def test_entropy_and_bin_boundaries():
    assert binary_entropy(0.5) == 1.0
    assert binary_entropy(0.001) < 0.02
    assert binary_entropy(0.999) < 0.02
    assert entropy_bin(0.4999) == "low"
    assert entropy_bin(0.5) == "medium"
    assert entropy_bin(0.8) == "high"
    assert permissiveness_bin(0.1) == "0.10-0.20"
    assert permissiveness_bin(1.0) == "0.90-1.00"


def test_entropy_strata_use_training_labels_only():
    experiment = LatentHoldoutExperiment(None)  # split evaluation performs no database access
    cells = [(word, query, int((word + query) % 3 == 0)) for word in range(6) for query in range(6)]
    _, held = supported_holdout(cells, 0.25, 19, min_support=3)
    held_pairs = {(word, query) for word, query, _ in held}
    changed = [(word, query, 1 - label if (word, query) in held_pairs else label)
               for word, query, label in cells]
    first = experiment._evaluate_split(cells, 0.25, 19, (1,), 0.1, 3, 0)
    second = experiment._evaluate_split(changed, 0.25, 19, (1,), 0.1, 3, 0)
    first_training = [(item["word_id"], item["query_id"], item["training_query_probability"],
                       item["training_query_entropy"], item["entropy_bin"], item["predictions"])
                      for item in first["heldout_details"]]
    second_training = [(item["word_id"], item["query_id"], item["training_query_probability"],
                        item["training_query_entropy"], item["entropy_bin"], item["predictions"])
                       for item in second["heldout_details"]]
    assert first_training == second_training
    assert [item["truth"] for item in first["heldout_details"]] != [item["truth"] for item in second["heldout_details"]]


def test_entropy_bin_metrics_include_only_assigned_cells():
    experiment = LatentHoldoutExperiment(None)
    cells = [(word, query, int(word < query)) for word in range(7) for query in range(7)]
    result = experiment._evaluate_split(cells, 0.3, 8, (1,), 0.1, 2, 0)
    total = sum(item["heldout_cells"] for item in result["entropy_strata"].values())
    assert total == result["heldout_cells"]
    for name, band in result["entropy_strata"].items():
        expected = sum(item["entropy_bin"] == name for item in result["heldout_details"])
        assert band["heldout_cells"] == expected
        if band["heldout_valid"] in (0, band["heldout_cells"]) and band["heldout_cells"]:
            assert band["metrics"]["global"]["roc_auc"] is None
