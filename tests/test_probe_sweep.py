import json
import pytest

from dumbmachine_learning.acquisition import (BalancedProbeWordSelector,
                                               word_exploration_value,
                                               word_partition_utility)
from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.experiments import ProbeSweep
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle import FakeOracle


def setup_probe_graph(db):
    CorpusIngester(db).ingest_documents([
        ("one", "Dogs chase cats."), ("two", "Birds eat seeds."),
        ("three", "People write books."), ("four", "Children build towers."),
    ])
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 4")]
    words = [db.add_word(f"probe-{index}") for index in range(12)]
    db.connection.commit()
    return queries, words


def test_word_side_utility_is_balanced_local_and_unknown_is_not_fake_evidence(db):
    queries, words = setup_probe_graph(db)
    balanced, skewed, sparse = words[:3]
    for query, judgment in zip(queries, [Judgment.VALID, Judgment.VALID, Judgment.INVALID, Judgment.INVALID]):
        db.store_observation(query, balanced, judgment, "fake")
    for query, judgment in zip(queries, [Judgment.VALID, Judgment.INVALID, Judgment.INVALID, Judgment.INVALID]):
        db.store_observation(query, skewed, judgment, "fake")
    db.store_observation(queries[0], sparse, Judgment.VALID, "fake")
    db.store_observation(queries[1], sparse, Judgment.INVALID, "fake")
    assert word_partition_utility(db, balanced, queries) > word_partition_utility(db, skewed, queries)
    assert word_partition_utility(db, sparse, queries) < word_partition_utility(db, balanced, queries)
    assert word_exploration_value(db, sparse, queries) > 0
    assert word_partition_utility(db, sparse, queries[:2]) > word_partition_utility(db, sparse, queries)


def test_probe_selector_is_deterministic(db):
    queries, _ = setup_probe_graph(db)
    selector = BalancedProbeWordSelector()
    first = selector.select(db, queries, 5, 42)
    second = selector.select(db, queries, 5, 42)
    assert [item.word_id for item in first] == [item.word_id for item in second]
    assert len({item.word_id for item in first}) == 5


def test_probe_sweep_persists_rectangular_plan_reuses_cache_and_reports(db, tmp_path):
    setup_probe_graph(db)
    oracle = FakeOracle(lambda sentence: Judgment.VALID if "probe" in sentence else Judgment.INVALID)
    harness = ProbeSweep(db, oracle)
    report = tmp_path / "probe.txt"
    run_id = harness.create(3, 3, 9, report)
    pairs = db.connection.execute(
        "SELECT * FROM experiment_probe_pairs WHERE run_id=? ORDER BY word_ordinal,query_ordinal", (run_id,)
    ).fetchall()
    assert pairs and not oracle.calls  # plan is complete before any oracle call
    first = pairs[0]
    db.store_observation(first["query_id"], first["word_id"], Judgment.INVALID, "preexisting")

    result = harness.run(run_id, output=report, progress=False)
    assert result.cache_hits == 1
    assert result.oracle_calls == len(oracle.calls) == len(pairs) - 1
    assert db.connection.execute(
        "SELECT COUNT(*) FROM experiment_probe_pairs WHERE run_id=? AND status='complete'", (run_id,)
    ).fetchone()[0] == len(pairs)
    payload = json.loads(report.with_suffix(".json").read_text(encoding="utf-8"))
    assert payload["summary"]["words_completed"] == 3
    assert payload["signatures"]
    assert "SPARSE SIGNATURE TABLE" in report.read_text(encoding="utf-8")


def test_probe_sweep_resumes_without_repeating_completed_pairs(db, tmp_path):
    setup_probe_graph(db)
    calls = []

    def interrupt(sentence):
        calls.append(sentence)
        if len(calls) > 1:
            raise RuntimeError("stop")
        return Judgment.INVALID

    run_id = ProbeSweep(db, FakeOracle(interrupt)).create(1, 3, 22, tmp_path / "resume-probe.txt")
    ProbeSweep(db, FakeOracle(interrupt)).run(run_id, progress=False)
    assert db.connection.execute("SELECT status FROM experiment_runs WHERE id=?", (run_id,)).fetchone()[0] == "failed"
    completed = db.connection.execute(
        "SELECT COUNT(*) FROM experiment_probe_pairs WHERE run_id=? AND status='complete'", (run_id,)
    ).fetchone()[0]
    remaining = db.connection.execute(
        "SELECT COUNT(*) FROM experiment_probe_pairs WHERE run_id=? AND status<>'complete'", (run_id,)
    ).fetchone()[0]
    oracle = FakeOracle(lambda _: Judgment.VALID)
    result = ProbeSweep(db, oracle).run(run_id, progress=False)
    assert result.words_completed == 1
    assert len(oracle.calls) == remaining
    assert completed == 1


def test_default_probe_report_name_uses_persistent_run_id(db, tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    setup_probe_graph(db)
    harness = ProbeSweep(db, FakeOracle(lambda _: Judgment.INVALID))
    run_id = harness.create(1, 1, 5)
    result = harness.run(run_id, progress=False)
    assert result.report_path.name == f"probe-sweep-run-{run_id}.txt"
    assert result.json_path.name == f"probe-sweep-run-{run_id}.json"


def test_worker_count_does_not_change_persisted_probe_plan(db):
    setup_probe_graph(db)
    harness = ProbeSweep(db, FakeOracle(lambda _: Judgment.VALID))
    one = harness.create(3, 3, 77)
    many = harness.create(3, 3, 77)
    plans = []
    for run_id in (one, many):
        plans.append([(row[0], row[1]) for row in db.connection.execute(
            "SELECT query_id,word_id FROM experiment_probe_pairs WHERE run_id=? ORDER BY word_ordinal,query_ordinal",
            (run_id,))])
    assert plans[0] == plans[1]
    harness.run(one, progress=False, workers=1)
    harness.run(many, progress=False, workers=10)
