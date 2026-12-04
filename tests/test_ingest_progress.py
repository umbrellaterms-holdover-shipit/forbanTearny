from dumbmachine_learning.corpus import CorpusIngester


def test_progress_bar_reports_ingestion_counts(db, monkeypatch):
    captured = {}

    class FakeProgress:
        def __init__(self, iterable, **options):
            captured["options"] = options
            self.iterable = iterable
            self.postfixes = []

        def __iter__(self):
            return iter(self.iterable)

        def set_postfix(self, **values):
            values.pop("refresh", None)
            self.postfixes.append(values)

        def close(self):
            captured["closed"] = True

    monkeypatch.setattr("dumbmachine_learning.corpus.ingest.tqdm", FakeProgress)
    stats = CorpusIngester(db).ingest_documents(
        [("one", "The dog ran."), ("two", "A bird sang.")], progress=True
    )

    assert captured["options"]["desc"] == "Ingesting corpus"
    assert captured["options"]["disable"] is False
    assert captured["closed"] is True
    assert stats.sentences == 2
