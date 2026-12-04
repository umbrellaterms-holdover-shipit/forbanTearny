from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.evaluation import create_holdout, evaluate_baselines
from dumbmachine_learning.models import Judgment


def test_holdout_isolation_and_metrics(db):
    CorpusIngester(db).ingest_documents([("x", "The dog runs.")])
    query = db.connection.execute("SELECT id FROM queries LIMIT 1").fetchone()[0]
    words = [db.add_word(w) for w in ["a", "b", "c", "d"]]
    for index, word in enumerate(words):
        db.store_observation(query, word, Judgment.VALID if index == 0 else Judgment.INVALID, "fake")
    moved = create_holdout(db, fraction=1.0, seed=7)
    assert moved == 4
    assert db.connection.execute("SELECT COUNT(*) FROM observations WHERE oracle<>'provenance'").fetchone()[0] == 0
    assert db.connection.execute("SELECT COUNT(*) FROM observations WHERE oracle='provenance'").fetchone()[0] == 3
    assert db.connection.execute("SELECT COUNT(*) FROM holdouts").fetchone()[0] == 4
    metrics = evaluate_baselines(db)
    assert metrics["always_invalid"]["total"] == 4
    assert metrics["always_invalid"]["correct"] == 3

