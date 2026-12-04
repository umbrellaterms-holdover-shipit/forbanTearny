from __future__ import annotations

import json
import zipfile
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator

from tqdm import tqdm

from ..db.database import Database
from .tokenizer import WORD_RE, normalize_word, split_sentences, tokenize


@dataclass
class IngestStats:
    documents: int = 0
    sentences: int = 0
    queries: int = 0
    skipped: int = 0
    vocabulary: int = 0
    rows_inserted: int = 0
    tokenization_seconds: float = 0.0
    sqlite_seconds: float = 0.0
    elapsed_seconds: float = 0.0
    messages_per_second: float = 0.0
    sentences_per_second: float = 0.0


class CorpusIngester:
    def __init__(self, db: Database, min_tokens: int = 2, max_tokens: int = 80, batch_size: int = 500) -> None:
        self.db = db
        self.min_tokens = min_tokens
        self.max_tokens = max_tokens
        self.batch_size = batch_size
        self.word_ids: dict[str, int] = {}

    def add_wordlist(self, path: str | Path) -> int:
        words = sorted({
            word for line in Path(path).read_text(encoding="utf-8").splitlines()
            if (word := normalize_word(line.strip())) and WORD_RE.fullmatch(word)
        })
        before = int(self.db.connection.execute("SELECT COUNT(*) FROM words").fetchone()[0])
        with self.db.transaction():
            self.db.connection.executemany("INSERT OR IGNORE INTO words(text) VALUES (?)", ((word,) for word in words))
        after = int(self.db.connection.execute("SELECT COUNT(*) FROM words").fetchone()[0])
        return after - before

    def ingest_documents(
        self, documents: Iterable[tuple[str, str]], *, progress: bool = False
    ) -> IngestStats:
        stats = IngestStats()
        started = time.perf_counter()
        document_stream = tqdm(
            documents,
            desc="Ingesting corpus",
            unit="message",
            dynamic_ncols=True,
            disable=not progress,
        )
        batch: list[tuple[str, str]] = []
        for source_id, text in document_stream:
            stats.documents += 1
            batch.append((source_id, text))
            if len(batch) >= self.batch_size:
                self._flush_batch(batch, stats)
                batch.clear()
            if progress:
                document_stream.set_postfix(
                    sentences=stats.sentences, vocabulary=stats.vocabulary,
                    queries=stats.queries, skipped=stats.skipped, refresh=False,
                )
        if batch:
            self._flush_batch(batch, stats)
        elapsed = time.perf_counter() - started
        stats.elapsed_seconds = elapsed
        stats.messages_per_second = stats.documents / elapsed if elapsed else 0.0
        stats.sentences_per_second = stats.sentences / elapsed if elapsed else 0.0
        document_stream.close()
        return stats

    def _flush_batch(self, batch: list[tuple[str, str]], stats: IngestStats) -> None:
        tokenize_started = time.perf_counter()
        prepared: list[tuple[str, str, list]] = []
        batch_words: set[str] = set()
        for source_id, text in batch:
            for index, sentence in enumerate(split_sentences(text)):
                tokens = tokenize(sentence)
                if not (self.min_tokens <= len(tokens) <= self.max_tokens) or not any(t.is_word for t in tokens):
                    stats.skipped += 1
                    continue
                prepared.append((f"{source_id}:{index}", sentence, tokens))
                batch_words.update(t.normalized for t in tokens if t.is_word and t.normalized)
        stats.tokenization_seconds += time.perf_counter() - tokenize_started
        write_started = time.perf_counter()
        unresolved = sorted(batch_words.difference(self.word_ids))
        if unresolved:
            with self.db.transaction():
                self.db.connection.executemany("INSERT OR IGNORE INTO words(text) VALUES (?)", ((w,) for w in unresolved))
                for start in range(0, len(unresolved), 900):
                    chunk = unresolved[start:start + 900]
                    placeholders = ",".join("?" for _ in chunk)
                    rows = self.db.connection.execute(
                        f"SELECT id,text FROM words WHERE text IN ({placeholders})", chunk
                    )
                    self.word_ids.update((str(row["text"]), int(row["id"])) for row in rows)
        sentences, queries, rows = self.db.add_sentence_batch(prepared, self.word_ids)
        stats.sqlite_seconds += time.perf_counter() - write_started
        stats.sentences += sentences
        stats.queries += queries
        stats.rows_inserted += rows
        stats.vocabulary = int(self.db.connection.execute("SELECT COUNT(*) FROM words").fetchone()[0])

    def ingest_path(
        self, path: str | Path, roles: set[str] | None = None, *, progress: bool = False
    ) -> IngestStats:
        path = Path(path)
        roles = roles or {"user", "assistant"}
        if path.suffix.lower() == ".zip":
            documents = self._zip_documents(path, roles)
        elif path.suffix.lower() == ".jsonl":
            documents = self._jsonl_documents(path.open("r", encoding="utf-8"), roles)
        else:
            documents = ((f"{path.name}:{i}", line) for i, line in enumerate(path.read_text(encoding="utf-8").splitlines()))
        return self.ingest_documents(documents, progress=progress)

    def _zip_documents(self, path: Path, roles: set[str]) -> Iterator[tuple[str, str]]:
        with zipfile.ZipFile(path) as archive:
            matches = [name for name in archive.namelist() if name.endswith("canonical_corpus/messages.jsonl")]
            if not matches:
                raise FileNotFoundError("canonical_corpus/messages.jsonl not found in archive")
            with archive.open(matches[0]) as raw:
                yield from self._jsonl_documents((line.decode("utf-8") for line in raw), roles)

    @staticmethod
    def _jsonl_documents(lines: Iterable[str], roles: set[str]) -> Iterator[tuple[str, str]]:
        for index, line in enumerate(lines):
            record = json.loads(line)
            if record.get("role") in roles and str(record.get("text", "")).strip():
                source = str(record.get("id") or record.get("message_id") or index)
                yield source, str(record["text"])

