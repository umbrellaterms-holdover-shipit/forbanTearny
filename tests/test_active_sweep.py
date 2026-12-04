import json
from types import SimpleNamespace

import numpy as np

from dumbmachine_learning.active_sweep import ActiveSweep
from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle.base import FakeOracle
def test_active_sweep_batches_deduplicates_refits_and_persists(db, tmp_path, monkeypatch):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Sweep{i} moves object{i}.") for i in range(8)])
    words = [db.add_word(f"sweep-word-{i}") for i in range(8)]
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 8")]
    # Seed a sparse diagonal, leaving many candidate pairs unknown.
    for index in range(8):
        db.store_observation(queries[index], words[index],
                             Judgment.VALID if index % 2 else Judgment.INVALID, "seed")

    fits = []
    class FakeSpace:
        def __init__(self, *args, **kwargs):
            fits.append(kwargs)
            self.min_word_observations = 50
            self.min_query_observations = 5
            self.cells = []
            self.model = SimpleNamespace(
                words=words, queries=queries, mu=0.0,
                wi={word: i for i, word in enumerate(words)},
                qi={query: i for i, query in enumerate(queries)},
                word_factors=np.zeros((len(words), 1)),
                query_factors=np.zeros((len(queries), 1)))
        def estimate(self, word, query):
            raise AssertionError("batch acquisition must not use scalar estimates")
        def word_parameters(self, word):
            return 0.0, np.zeros(1), 1
        def query_parameters(self, query):
            return 0.0, np.zeros(1), 1

    monkeypatch.setattr("dumbmachine_learning.active_sweep.LatentMembershipModel", FakeSpace)
    progress_updates = []
    class RecordingProgress:
        def __init__(self, *args, **kwargs):
            pass
        def set_postfix(self, **kwargs):
            progress_updates.append(kwargs)
        def update(self, amount):
            pass
        def close(self):
            pass
        @staticmethod
        def write(message):
            pass
    monkeypatch.setattr("dumbmachine_learning.active_sweep.tqdm", RecordingProgress)
    oracle = FakeOracle(lambda sentence: Judgment.VALID if "word" in sentence else Judgment.INVALID)
    sweep = ActiveSweep(db, oracle)
    output = tmp_path / "active-sweep.txt"
    run_id = sweep.create(4, workers=2, seed=11, exploration=.5,
                          refit_every=2, rank=1, output=output, pool_size=8)
    before = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    result = sweep.run(run_id, progress=True)
    after = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    assert result.new_judgments == 4 and after == before + 4
    rows = db.connection.execute(
        "SELECT * FROM active_sweep_pairs WHERE run_id=? ORDER BY ordinal", (run_id,)).fetchall()
    log_rows = db.connection.execute(
        "SELECT * FROM active_sweep_judgments WHERE run_id=? ORDER BY judgment_index",
        (run_id,)).fetchall()
    assert len(rows) == 4 and all(row["status"] == "complete" for row in rows)
    assert len({(row["word_id"], row["query_id"]) for row in rows}) == 4
    assert {row["mode"] for row in rows} == {"active", "explore"}
    assert {row["selection_origin"] for row in rows} == {"active", "planned-explore"}
    assert [row["judgment_index"] for row in log_rows] == [1, 2, 3, 4]
    assert len({row["pair_ordinal"] for row in log_rows}) == 4
    assert all(row["judgment_name"] in {"VALID", "INVALID", "UNCERTAIN"}
               for row in log_rows)
    assert all(row["refit_number"] >= 1 for row in log_rows)
    assert all(row["global_judgment_index"] is not None for row in log_rows)
    assert len(fits) >= 2
    payload = json.loads(result.json_path.read_text())
    assert payload["total_new_judgments"] == 4
    assert payload["model_refits_this_invocation"] >= 2
    assert payload["planned_active"] == 2
    assert payload["actual_active"] == 2
    assert payload["planned_exploration"] == 2
    assert payload["fallback_exploration"] == 0
    assert payload["latest_pool_diagnostics"] is not None
    assert payload["configuration"]["query_traversal_cursor"]["query_id"] >= 1
    assert payload["latest_pool_diagnostics"]["query_window_fresh"] > 0
    assert payload["configuration"]["query_windows_visited"] >= 1
    assert any({"adaptable_words", "established_words", "promoted_words"}
               <= set(update) for update in progress_updates)
    # A completed run resumes without issuing duplicate oracle calls.
    call_count = len(oracle.calls)
    resumed = sweep.run(run_id, progress=False)
    assert resumed.new_judgments == 4 and len(oracle.calls) == call_count
    assert db.connection.execute(
        "SELECT COUNT(*) FROM active_sweep_judgments WHERE run_id=?", (run_id,)).fetchone()[0] == 4


def test_endpoint_pool_excludes_disconnected_sparse_endpoints(db):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Bridge{i} moves object{i}.") for i in range(4)])
    query_ids = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 4")]
    established_word = db.add_word("established")
    adaptable_word = db.add_word("adaptable")
    disconnected_word = db.add_word("disconnected")
    db.store_observation(query_ids[0], established_word, Judgment.VALID, "seed")
    db.store_observation(query_ids[0], adaptable_word, Judgment.INVALID, "seed")
    db.store_observation(query_ids[3], disconnected_word, Judgment.INVALID, "seed")
    sweep = ActiveSweep(db, FakeOracle(lambda _: Judgment.VALID))
    statements = []
    db.connection.set_trace_callback(statements.append)
    try:
        pool, diagnostics = sweep._endpoint_pool(
            "word", 8, {disconnected_word, adaptable_word}, [established_word],
            query_ids[:2], 50)
    finally:
        db.connection.set_trace_callback(None)

    assert adaptable_word in pool
    assert established_word in pool
    assert disconnected_word not in pool
    assert diagnostics["eligible"] >= 1
    assert diagnostics["no_bridge"] >= 1
    assert diagnostics["established"] == 1
    assert sum("WITH endpoint_support" in statement for statement in statements) == 1
    assert not any(" OFFSET " in statement.upper() for statement in statements)


def test_diagnostic_is_zero_oracle_and_fallback_reason_is_persisted(db, tmp_path, monkeypatch):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Diagnostic{i} moves target{i}.") for i in range(4)])
    words = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM words ORDER BY id LIMIT 4")]
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 4")]

    class UnadaptableSpace:
        def __init__(self, *args, **kwargs):
            self.min_word_observations = 50
            self.min_query_observations = 5
            self.model = SimpleNamespace(words=words, queries=queries, mu=0.0)
        def word_parameters(self, word):
            return None
        def query_parameters(self, query):
            return None

    class ForbiddenOracle:
        name = "forbidden"
        version = "1"
        def judge(self, sentence):
            raise AssertionError("diagnostic must not call the oracle")

    monkeypatch.setattr("dumbmachine_learning.active_sweep.LatentMembershipModel", UnadaptableSpace)
    sweep = ActiveSweep(db, ForbiddenOracle())
    before = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    report, path = sweep.diagnose(
        batches=2, active_slots=2, rank=1, pool_size=4,
        output=tmp_path / "planner-diagnostic.json", progress=False)
    after = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    assert before == after
    assert report["zero_oracle_calls"] is True
    assert report["planner_starvation_reproduced"] is True
    assert report["fallback_reasons"] == {"word_endpoint_adaptation_unavailable": 4}
    assert json.loads(path.read_text())["observations_unchanged"] is True

    run_id = sweep.create(2, workers=1, exploration=0, rank=1, pool_size=4)
    candidates = sweep._select_batch(
        UnadaptableSpace(), 2, 0, __import__("random").Random(1), 4,
        set(), set(), run_id, 1)
    assert candidates and all(item.fallback_reason == "word_endpoint_adaptation_unavailable"
                              for item in candidates)
    sweep._persist_plan(run_id, 1, candidates)
    assert {row[0] for row in db.connection.execute(
        "SELECT fallback_reason FROM active_sweep_pairs WHERE run_id=?", (run_id,))} == {
            "word_endpoint_adaptation_unavailable"}


def test_query_traversal_skips_exhausted_keyset_window(db):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Cursor{i} moves item{i}.") for i in range(4)])
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 6")]
    usable_words = [db.add_word("usable-one"), db.add_word("usable-two")]
    bridge_only_word = db.add_word("background-bridge")
    # Equal support keeps query-id as the deterministic tie breaker. The first
    # window is fully observed against usable words; the second has one unknown edge.
    for query in queries[:2]:
        for word in usable_words:
            db.store_observation(query, word, Judgment.INVALID, "seed")
    for query in queries[2:]:
        db.store_observation(query, usable_words[0], Judgment.INVALID, "seed")
        db.store_observation(query, bridge_only_word, Judgment.INVALID, "seed")
    sweep = ActiveSweep(db, FakeOracle())

    pool, diagnostics, cursor = sweep._query_endpoint_pool(
        2, set(), [], [*usable_words, bridge_only_word], 5,
        usable_words, set(), None)

    assert pool == queries[2:4]
    assert diagnostics["windows_examined"] == 2
    assert diagnostics["exhausted_skipped"] == 2
    assert diagnostics["pairable_collected"] == 2
    assert cursor == (3, queries[3])

    next_pool, next_diagnostics, next_cursor = sweep._query_endpoint_pool(
        2, set(), [], [*usable_words, bridge_only_word], 5,
        usable_words, set(), cursor, refresh_eligible=False)
    assert next_pool == queries[4:]
    assert not set(pool) & set(next_pool)
    assert next_diagnostics["pairable_collected"] == 2
    assert next_cursor == (3, queries[-1])


def test_active_sweep_bootstraps_raw_word_into_sparse_frontier(db, tmp_path, monkeypatch):
    CorpusIngester(db).ingest_documents(
        [(str(i), f"Bootstrap{i} moves item{i}.") for i in range(3)])
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT id FROM queries ORDER BY id LIMIT 4")]
    established_words = list(dict.fromkeys(int(db.connection.execute(
        """SELECT word_id FROM sentence_tokens token JOIN queries query
           ON query.sentence_id=token.sentence_id AND query.slot_position=token.position
           WHERE query.id=?""", (query,)).fetchone()[0]) for query in queries))
    db.add_word("aggressive-raw-one")
    db.add_word("aggressive-raw-two")
    db.add_word("aggressive-raw-three")

    class BootstrapSpace:
        def __init__(self, database, *args, **kwargs):
            self.db = database
            self.min_word_observations = 50
            self.min_query_observations = 1
            self.cells = [(word, query, int((wi + qi) % 2 == 0))
                          for wi, word in enumerate(established_words)
                          for qi, query in enumerate(queries)]
            self.model = SimpleNamespace(
                words=established_words, queries=queries, mu=0.0,
                wi={word: i for i, word in enumerate(established_words)},
                qi={query: i for i, query in enumerate(queries)},
                word_bias=np.zeros(len(established_words)),
                query_bias=np.zeros(len(queries)),
                word_factors=np.zeros((len(established_words), 1)),
                query_factors=np.zeros((len(queries), 1)))
        def word_parameters(self, word):
            if word in self.model.wi:
                return 0.0, np.zeros(1), 1
            bridged = self.db.connection.execute(
                f"SELECT 1 FROM observations WHERE word_id=? AND query_id IN "
                f"({','.join('?' for _ in queries)}) AND judgment IN (0,1) LIMIT 1",
                (word, *queries)).fetchone()
            return (0.0, np.zeros(1), 1) if bridged else None
        def query_parameters(self, query):
            return 0.0, np.zeros(1), 2

    monkeypatch.setattr("dumbmachine_learning.active_sweep.LatentMembershipModel", BootstrapSpace)
    sweep = ActiveSweep(db, FakeOracle(lambda _: Judgment.VALID))
    run_id = sweep.create(8, workers=2, exploration=0, rank=1,
                          output=tmp_path / "bootstrap.txt", pool_size=8,
                          aggressive_word_frontier=True, word_frontier_target=2)
    result = sweep.run(run_id, progress=False)
    rows = db.connection.execute(
        "SELECT * FROM active_sweep_pairs WHERE run_id=?", (run_id,)).fetchall()
    origins = [row["selection_origin"] for row in rows]
    assert origins.count("word-bootstrap") == 2
    assert origins.count("word-development") >= 2
    assert origins.count("query-active") >= 2
    assert not any(row["selection_origin"] == "fallback-explore" for row in rows)
    bootstrap_words = {int(row["word_id"]) for row in rows
                       if row["selection_origin"] == "word-bootstrap"}
    supports = sweep._supports("word", sorted(bootstrap_words))
    assert all(supports[word] >= 2 for word in bootstrap_words)
    report = json.loads(result.json_path.read_text())
    assert report["word_frontier"]["aggressive_enabled"] is True
    assert report["word_frontier"]["target_sparse_word_cohort"] == 2
    assert report["word_frontier"]["word_bootstrap_judgments"] == 2
    assert report["word_frontier"]["new_adaptable_sparse_words"] == 2
    assert report["word_frontier"]["word_development_judgments"] >= 2
    assert report["word_frontier"]["adaptable_sparse_words"] >= 2
    assert report["word_frontier"]["starting_established_words"] == 3
    assert report["word_frontier"]["ending_established_words"] == 3
    assert report["word_frontier"]["promotions_during_run"] == 0


def test_established_word_lifecycle_counts_promotions_without_redefining_words(db):
    config = {}
    initial = SimpleNamespace(model=SimpleNamespace(words=[10, 20]))
    promoted = SimpleNamespace(model=SimpleNamespace(words=[10, 20, 30]))
    assert ActiveSweep._established_word_lifecycle(initial, config) == {
        "starting_established_words": 2,
        "ending_established_words": 2,
        "promotions_during_run": 0,
    }
    assert ActiveSweep._established_word_lifecycle(promoted, config) == {
        "starting_established_words": 2,
        "ending_established_words": 3,
        "promotions_during_run": 1,
    }
