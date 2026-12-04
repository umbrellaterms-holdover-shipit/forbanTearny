import json

import pytest

from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.experiments import DiscoverySweep, sample_seed_queries
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle import FakeOracle


def setup_sweep_corpus(db):
    CorpusIngester(db, batch_size=2).ingest_documents([
        ("one", "Dogs chase cats."),
        ("two", "Birds eat seeds."),
        ("three", "People write books."),
        ("four", "Children build towers."),
        ("five", "Rivers cross valleys."),
    ])
    for index in range(30):
        db.add_word(f"candidate-{index}")
    db.connection.commit()


def test_seed_query_sampling_is_deterministic_and_sentence_distinct(db):
    setup_sweep_corpus(db)
    first = sample_seed_queries(db, 4, 42)
    second = sample_seed_queries(db, 4, 42)
    assert first == second
    assert len(first) == len(set(first)) == 4
    sentence_ids = [db.connection.execute("SELECT sentence_id FROM queries WHERE id=?", (q,)).fetchone()[0] for q in first]
    assert len(sentence_ids) == len(set(sentence_ids))


def test_sweep_persists_plan_runs_games_and_writes_reports(db, tmp_path):
    setup_sweep_corpus(db)
    oracle = FakeOracle(lambda sentence: Judgment.VALID if "candidate-1" in sentence else Judgment.INVALID)
    harness = DiscoverySweep(db, oracle)
    report = tmp_path / "sweep.txt"
    run_id = harness.create(3, 2, 7, report)
    planned = db.connection.execute(
        "SELECT * FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal", (run_id,)
    ).fetchall()
    assert len(planned) == 3
    assert all(row["game_id"] is None for row in planned)  # full seed plan exists before calls

    result = harness.run(run_id, output=report, progress=False)
    assert result.queries_completed == 3
    assert result.oracle_calls == len(oracle.calls) == 6
    assert report.exists() and report.with_suffix(".json").exists()
    payload = json.loads(report.with_suffix(".json").read_text(encoding="utf-8"))
    assert payload["summary"]["queries_completed"] == 3
    assert len(payload["queries"]) == 3
    assert "SPARSE CROSS-QUERY SIGNATURES" in report.read_text(encoding="utf-8")
    assert all(item["game_id"] is not None for item in payload["queries"])


def test_failed_sweep_resumes_stored_plan_without_duplicate_calls(db, tmp_path):
    setup_sweep_corpus(db)
    calls = []

    def fail_after_one(sentence):
        calls.append(sentence)
        if len(calls) > 1:
            raise RuntimeError("simulated interruption")
        return Judgment.INVALID

    harness = DiscoverySweep(db, FakeOracle(fail_after_one))
    run_id = harness.create(2, 2, 11, tmp_path / "resume.txt")
    original_plan = [row[0] for row in db.connection.execute(
        "SELECT query_id FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal", (run_id,)
    )]
    harness.run(run_id, progress=False)
    assert db.connection.execute("SELECT status FROM experiment_runs WHERE id=?", (run_id,)).fetchone()[0] == "failed"

    resumed_oracle = FakeOracle(lambda _: Judgment.INVALID)
    result = DiscoverySweep(db, resumed_oracle).run(run_id, progress=False)
    resumed_plan = [row[0] for row in db.connection.execute(
        "SELECT query_id FROM experiment_run_queries WHERE run_id=? ORDER BY ordinal", (run_id,)
    )]
    assert resumed_plan == original_plan
    assert result.queries_completed == 2
    assert len(resumed_oracle.calls) == 3  # one completed call was retained


def test_sparse_similarity_uses_only_shared_observations():
    signatures = [
        {"word": "a", "answers": {"1": "+", "2": "+"}},
        {"word": "b", "answers": {"1": "-", "2": "+"}},
        {"word": "c", "answers": {"1": "+"}},
    ]
    result = DiscoverySweep._similarities(signatures, [1, 2])[0]
    assert result["shared"] == 2
    assert result["agreement_rate"] == 0.5


def test_default_report_name_uses_persistent_run_id(db, tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    setup_sweep_corpus(db)
    harness = DiscoverySweep(db, FakeOracle(lambda _: Judgment.INVALID))
    run_id = harness.create(1, 1, 3)
    result = harness.run(run_id, progress=False)
    assert result.report_path.name == f"discovery-sweep-run-{run_id}.txt"
    assert result.json_path.name == f"discovery-sweep-run-{run_id}.json"
