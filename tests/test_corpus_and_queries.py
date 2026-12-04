from dumbmachine_learning.corpus import CorpusIngester, tokenize
from dumbmachine_learning.queries import query_text, substitute


def test_migration_is_idempotent(db):
    db.migrate()
    assert db.connection.execute("SELECT MAX(version) FROM schema_migrations").fetchone()[0] == 1


def test_ingestion_preserves_provenance_punctuation_and_queries(db):
    stats = CorpusIngester(db).ingest_documents([("message-1", 'Oh, I am very happy today. "Really?"')])
    assert stats.sentences == 2
    assert stats.queries == 7
    query = db.connection.execute(
        "SELECT q.id FROM queries q JOIN sentence_tokens t ON t.sentence_id=q.sentence_id AND t.position=q.slot_position WHERE t.literal='am'"
    ).fetchone()
    assert query_text(db, query[0]) == "Oh, I ___ very happy today."
    assert substitute(db, query[0], "feel") == "Oh, I feel very happy today."
    punctuation = db.connection.execute("SELECT literal,word_id FROM sentence_tokens WHERE is_word=0 ORDER BY sentence_id,position").fetchall()
    assert [(r[0], r[1]) for r in punctuation] == [(",", None), (".", None), ('"', None), ("?", None), ('"', None)]


def test_normalizes_words_without_losing_surface_form():
    tokens = tokenize("Dogs aren't dog-like.")
    assert [(t.literal, t.normalized) for t in tokens if t.is_word] == [
        ("Dogs", "dogs"), ("aren't", "aren't"), ("dog-like", "dog-like")
    ]


def test_duplicate_source_sentence_is_idempotent(db):
    ingester = CorpusIngester(db)
    first = ingester.ingest_documents([("x", "The dog ran.")])
    second = ingester.ingest_documents([("x", "The dog ran.")])
    assert (first.sentences, second.sentences) == (1, 0)


def test_ingest_creates_grounded_provenance_observations(db):
    stats = CorpusIngester(db, batch_size=2).ingest_documents([
        ("one", "The dog ran."), ("two", "The dog slept."),
    ])
    assert stats.sentences == 2
    assert db.connection.execute("SELECT COUNT(*) FROM observations WHERE oracle='provenance'").fetchone()[0] == stats.queries
    assert db.connection.execute("SELECT COUNT(*) FROM words WHERE text='the'").fetchone()[0] == 1


def test_batch_restart_is_idempotent(db):
    documents = [(str(i), "The dog ran.") for i in range(7)]
    ingester = CorpusIngester(db, batch_size=3)
    first = ingester.ingest_documents(documents)
    second = ingester.ingest_documents(documents)
    assert first.sentences == 7
    assert second.sentences == 0
    assert db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0] == first.queries

