import json

from dumbmachine_learning.acquisition import ObservedAnchorSelector
from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.experiments import ProbeSweep
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle import FakeOracle


def build_anchor_graph(db):
    CorpusIngester(db).ingest_documents([
        (f"doc-{index}", f"Subject{index} observes object{index} carefully.")
        for index in range(8)
    ])
    queries = [int(row[0]) for row in db.connection.execute(
        "SELECT MIN(id) FROM queries GROUP BY sentence_id ORDER BY sentence_id")]
    words = [db.add_word(f"candidate-{index}") for index in range(10)]
    patterns = (
        (1, 1, 1, 0, 0, 0),
        (1, 1, 1, 0, 0, 0),
        (0, 0, 0, 1, 1, 1),
        (1, 1, 1, 1, 1, 0),
    )
    for word_id, pattern in zip(words, patterns):
        for query_id, value in zip(queries, pattern):
            db.store_observation(query_id, word_id, Judgment(value), "fixture")
    return queries, words


def test_anchor_selector_honors_support_entropy_and_diversity(db):
    _, words = build_anchor_graph(db)
    selector = ObservedAnchorSelector()
    selected = selector.select_words(db, 2, 6, 17)
    selected_ids = {item.id for item in selected}
    assert words[2] in selected_ids
    assert len(selected_ids & {words[0], words[1]}) == 1
    assert all(item.binary_degree == 6 for item in selected)
    assert selector.select_words(db, 4, 100, 17) == []


def test_anchored_plan_has_exact_roles_quadrants_and_connectivity(db):
    build_anchor_graph(db)
    harness = ProbeSweep(db, FakeOracle(lambda _: Judgment.VALID))
    run_id = harness.create(5, 4, 46, anchor_words=2, anchor_queries=2,
                            anchor_min_word_support=6, anchor_min_query_support=4)
    word_roles = dict(db.connection.execute(
        "SELECT role,COUNT(*) FROM experiment_run_words WHERE run_id=? GROUP BY role", (run_id,)))
    query_roles = dict(db.connection.execute(
        "SELECT role,COUNT(*) FROM experiment_run_queries WHERE run_id=? GROUP BY role", (run_id,)))
    quadrants = dict(db.connection.execute(
        "SELECT quadrant,COUNT(*) FROM experiment_probe_pairs WHERE run_id=? GROUP BY quadrant", (run_id,)))
    assert word_roles == {"anchor": 2, "exploratory": 3}
    assert query_roles == {"anchor": 2, "exploratory": 2}
    assert quadrants == {"AA": 4, "AE": 4, "EA": 6, "EE": 6}
    assert db.connection.execute(
        "SELECT COUNT(*) FROM experiment_probe_pairs WHERE run_id=? AND known_before=1", (run_id,)
    ).fetchone()[0] > 0
    assert db.connection.execute(
        """SELECT COUNT(DISTINCT p.word_id) FROM experiment_probe_pairs p
           JOIN experiment_run_words w ON w.run_id=p.run_id AND w.word_id=p.word_id
           WHERE p.run_id=? AND w.role='exploratory' AND p.quadrant='EA'""", (run_id,)
    ).fetchone()[0] == 3
    assert db.connection.execute(
        """SELECT COUNT(DISTINCT p.query_id) FROM experiment_probe_pairs p
           JOIN experiment_run_queries q ON q.run_id=p.run_id AND q.query_id=p.query_id
           WHERE p.run_id=? AND q.role='exploratory' AND p.quadrant='AE'""", (run_id,)
    ).fetchone()[0] == 2


def test_anchor_shortage_fills_exploratory_slots_and_is_reported(db, tmp_path):
    build_anchor_graph(db)
    harness = ProbeSweep(db, FakeOracle(lambda _: Judgment.INVALID))
    report = tmp_path / "shortage.txt"
    run_id = harness.create(5, 4, 91, report, anchor_words=4, anchor_queries=4,
                            anchor_min_word_support=100, anchor_min_query_support=100)
    result = harness.run(run_id, output=report, progress=False)
    payload = json.loads(result.json_path.read_text(encoding="utf-8"))
    assert payload["anchor_plan"] == {
        "anchor_words": 0, "exploratory_words": 5,
        "anchor_queries": 0, "exploratory_queries": 4,
    }
    assert payload["anchor_shortage"] == {"words": 4, "queries": 4}
    assert len(payload["warnings"]) == 2


def test_known_rectangle_cells_are_cached_and_plan_is_deterministic(db, tmp_path):
    build_anchor_graph(db)
    oracle = FakeOracle(lambda _: Judgment.INVALID)
    harness = ProbeSweep(db, oracle)
    options = dict(anchor_words=2, anchor_queries=2,
                   anchor_min_word_support=6, anchor_min_query_support=4)
    first = harness.create(5, 4, 123, tmp_path / "first.txt", **options)
    second = harness.create(5, 4, 123, tmp_path / "second.txt", **options)

    def plan(run_id):
        return [tuple(row) for row in db.connection.execute(
            """SELECT word_id,query_id,quadrant,known_before FROM experiment_probe_pairs
               WHERE run_id=? ORDER BY word_ordinal,query_ordinal""", (run_id,))]

    assert plan(first) == plan(second)
    known = sum(row[3] for row in plan(first))
    result = harness.run(first, progress=False, workers=4)
    assert result.cache_hits == known
    assert result.oracle_calls == len(plan(first)) - known
