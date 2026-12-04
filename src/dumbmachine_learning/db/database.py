from __future__ import annotations

import json
import sqlite3
from contextlib import contextmanager
from forbantearny.config import resource_path
from pathlib import Path
from typing import Any, Iterator, Sequence

from ..models import Judgment, Token

# The schema remains a single idempotent baseline; existing M0 databases are
# upgraded by CREATE TABLE/INDEX IF NOT EXISTS statements in schema.sql.
SCHEMA_VERSION = 1


class Database:
    """Thin transactional view over the canonical SQLite state."""

    def __init__(self, path: str | Path | None = None) -> None:
        self.path = resource_path("data") / "dumbmachine.db" if path is None else Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.connection = sqlite3.connect(self.path)
        self.connection.row_factory = sqlite3.Row
        self.connection.execute("PRAGMA foreign_keys = ON")
        self.connection.execute("PRAGMA journal_mode = WAL")
        self.connection.execute("PRAGMA synchronous = NORMAL")

    def close(self) -> None:
        self.connection.close()

    def __enter__(self) -> Database:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()

    @contextmanager
    def transaction(self) -> Iterator[sqlite3.Connection]:
        with self.connection:
            yield self.connection

    def migrate(self) -> None:
        schema = (resource_path("assets") / "schemas/dumbmachine_learning.sql").read_text(encoding="utf-8")
        with self.transaction():
            self.connection.executescript(schema)
            self.connection.execute(
                "INSERT OR IGNORE INTO schema_migrations(version) VALUES (?)", (SCHEMA_VERSION,)
            )
            columns = {str(row[1]) for row in self.connection.execute("PRAGMA table_info(game_steps)")}
            if "exploration_value" not in columns:
                self.connection.execute("ALTER TABLE game_steps ADD COLUMN exploration_value REAL NOT NULL DEFAULT 0")
            if "sqlite_ms" not in columns:
                self.connection.execute("ALTER TABLE game_steps ADD COLUMN sqlite_ms REAL NOT NULL DEFAULT 0")
            if "profile_json" not in columns:
                self.connection.execute("ALTER TABLE game_steps ADD COLUMN profile_json TEXT NOT NULL DEFAULT '{}'")
            probe_columns = {str(row[1]) for row in self.connection.execute("PRAGMA table_info(experiment_probe_pairs)")}
            for name, definition in (
                ("completion_ordinal", "INTEGER"), ("completed_at", "TEXT"),
                ("attempts", "INTEGER NOT NULL DEFAULT 0"),
                ("retry_attempts", "INTEGER NOT NULL DEFAULT 0"), ("error", "TEXT"),
            ):
                if name not in probe_columns:
                    self.connection.execute(f"ALTER TABLE experiment_probe_pairs ADD COLUMN {name} {definition}")
            for table in ("experiment_run_words", "experiment_run_queries"):
                endpoint_columns = {str(row[1]) for row in self.connection.execute(f"PRAGMA table_info({table})")}
                for name, definition in (
                    ("role", "TEXT NOT NULL DEFAULT 'exploratory'"),
                    ("binary_degree", "INTEGER NOT NULL DEFAULT 0"),
                    ("valid_count", "INTEGER NOT NULL DEFAULT 0"),
                    ("invalid_count", "INTEGER NOT NULL DEFAULT 0"),
                    ("entropy", "REAL NOT NULL DEFAULT 0"), ("anchor_score", "REAL"),
                ):
                    if name not in endpoint_columns:
                        self.connection.execute(f"ALTER TABLE {table} ADD COLUMN {name} {definition}")
            probe_columns = {str(row[1]) for row in self.connection.execute("PRAGMA table_info(experiment_probe_pairs)")}
            for name, definition in (("quadrant", "TEXT NOT NULL DEFAULT 'EE'"),
                                     ("known_before", "INTEGER NOT NULL DEFAULT 0")):
                if name not in probe_columns:
                    self.connection.execute(f"ALTER TABLE experiment_probe_pairs ADD COLUMN {name} {definition}")
            sweep_columns = {str(row[1]) for row in self.connection.execute(
                "PRAGMA table_info(active_sweep_pairs)")}
            if "selection_origin" not in sweep_columns:
                self.connection.execute(
                    "ALTER TABLE active_sweep_pairs ADD COLUMN selection_origin TEXT NOT NULL DEFAULT 'legacy'")
            if "fallback_reason" not in sweep_columns:
                self.connection.execute("ALTER TABLE active_sweep_pairs ADD COLUMN fallback_reason TEXT")
            judgment_columns = {str(row[1]) for row in self.connection.execute(
                "PRAGMA table_info(active_sweep_judgments)")}
            if judgment_columns and "fallback_reason" not in judgment_columns:
                self.connection.execute("ALTER TABLE active_sweep_judgments ADD COLUMN fallback_reason TEXT")

    def add_word(self, text: str) -> int:
        self.connection.execute("INSERT OR IGNORE INTO words(text) VALUES (?)", (text,))
        row = self.connection.execute("SELECT id FROM words WHERE text = ?", (text,)).fetchone()
        assert row is not None
        return int(row[0])

    def word_id(self, text: str) -> int | None:
        row = self.connection.execute("SELECT id FROM words WHERE text = ?", (text,)).fetchone()
        return None if row is None else int(row[0])

    def add_sentence(self, text: str, source_id: str | None, tokens: Sequence[Token]) -> tuple[int, int]:
        with self.transaction():
            cur = self.connection.execute(
                """INSERT OR IGNORE INTO sentences(source_id,text)
                   SELECT ?,? WHERE (? IS NULL AND NOT EXISTS
                     (SELECT 1 FROM sentences WHERE source_id IS NULL AND text=?))
                   OR (? IS NOT NULL AND NOT EXISTS
                     (SELECT 1 FROM sentences WHERE source_id=?))""",
                (source_id, text, source_id, text, source_id, source_id)
            )
            if cur.rowcount == 1:
                sentence_id = int(cur.lastrowid)
            else:
                row = self.connection.execute(
                    "SELECT id FROM sentences WHERE source_id IS ? AND (? IS NOT NULL OR text=?) ORDER BY id LIMIT 1",
                    (source_id, source_id, text),
                ).fetchone()
                assert row is not None
                return int(row[0]), 0
            query_count = 0
            for position, token in enumerate(tokens):
                word_id = self.add_word(token.normalized) if token.is_word and token.normalized else None
                self.connection.execute(
                    "INSERT INTO sentence_tokens(sentence_id, position, word_id, literal, is_word) VALUES (?, ?, ?, ?, ?)",
                    (sentence_id, position, word_id, token.literal, int(token.is_word)),
                )
                if token.is_word:
                    query_cur = self.connection.execute(
                        "INSERT INTO queries(sentence_id, slot_position) VALUES (?, ?)",
                        (sentence_id, position),
                    )
                    self.connection.execute(
                        """INSERT OR IGNORE INTO observations
                           (query_id,word_id,judgment,oracle,oracle_version)
                           VALUES (?,?,1,'provenance','1')""", (int(query_cur.lastrowid), word_id),
                    )
                    query_count += 1
            return sentence_id, query_count

    def add_sentence_batch(
        self, prepared: Sequence[tuple[str, str, Sequence[Token]]], word_ids: dict[str, int]
    ) -> tuple[int, int, int]:
        """Insert a pre-tokenized batch in one transaction and return sentence/query/row counts."""
        if not prepared:
            return 0, 0, 0
        created: list[tuple[int, Sequence[Token]]] = []
        token_rows: list[tuple[int, int, int | None, str, int]] = []
        query_rows: list[tuple[int, int]] = []
        with self.transaction():
            for source_id, sentence, tokens in prepared:
                cur = self.connection.execute(
                    """INSERT OR IGNORE INTO sentences(source_id,text)
                       SELECT ?,? WHERE NOT EXISTS (SELECT 1 FROM sentences WHERE source_id=?)""",
                    (source_id, sentence, source_id),
                )
                if cur.rowcount:
                    created.append((int(cur.lastrowid), tokens))
            for sentence_id, tokens in created:
                for position, token in enumerate(tokens):
                    word_id = word_ids[token.normalized] if token.is_word and token.normalized else None
                    token_rows.append((sentence_id, position, word_id, token.literal, int(token.is_word)))
                    if token.is_word:
                        query_rows.append((sentence_id, position))
            self.connection.executemany(
                "INSERT INTO sentence_tokens(sentence_id,position,word_id,literal,is_word) VALUES (?,?,?,?,?)",
                token_rows,
            )
            self.connection.executemany(
                "INSERT INTO queries(sentence_id,slot_position) VALUES (?,?)", query_rows,
            )
            if created:
                low, high = created[0][0], created[-1][0]
                provenance = self.connection.execute(
                    """SELECT q.id,t.word_id FROM queries q JOIN sentence_tokens t
                       ON t.sentence_id=q.sentence_id AND t.position=q.slot_position
                       WHERE q.sentence_id BETWEEN ? AND ?""", (low, high),
                ).fetchall()
                self.connection.executemany(
                    """INSERT OR IGNORE INTO observations
                       (query_id,word_id,judgment,oracle,oracle_version) VALUES (?,?,1,'provenance','1')""",
                    ((int(row[0]), int(row[1])) for row in provenance),
                )
        return len(created), len(query_rows), len(token_rows) + len(query_rows) + len(created)

    def query_tokens(self, query_id: int) -> tuple[sqlite3.Row, list[sqlite3.Row]]:
        query = self.connection.execute(
            "SELECT q.*, s.text AS source_text, s.source_id FROM queries q JOIN sentences s ON s.id=q.sentence_id WHERE q.id=?",
            (query_id,),
        ).fetchone()
        if query is None:
            raise KeyError(f"unknown query {query_id}")
        tokens = self.connection.execute(
            "SELECT * FROM sentence_tokens WHERE sentence_id=? ORDER BY position", (query["sentence_id"],)
        ).fetchall()
        return query, list(tokens)

    def observation(self, query_id: int, word_id: int) -> Judgment | None:
        row = self.connection.execute(
            "SELECT judgment FROM observations WHERE query_id=? AND word_id=?", (query_id, word_id)
        ).fetchone()
        return None if row is None else Judgment(row[0])

    def store_observation(
        self, query_id: int, word_id: int, judgment: Judgment, oracle: str, oracle_version: str | None = None
    ) -> bool:
        cur = self.connection.execute(
            "INSERT OR IGNORE INTO observations(query_id, word_id, judgment, oracle, oracle_version) VALUES (?, ?, ?, ?, ?)",
            (query_id, word_id, int(judgment), oracle, oracle_version),
        )
        self.connection.commit()
        return cur.rowcount == 1

    def create_population(
        self, name: str, word_ids: Sequence[int] | None = None, description: str | None = None
    ) -> int:
        with self.transaction():
            self.connection.execute(
                "INSERT OR IGNORE INTO candidate_populations(name, description) VALUES (?, ?)",
                (name, description),
            )
            population_id = int(self.connection.execute(
                "SELECT id FROM candidate_populations WHERE name=?", (name,)
            ).fetchone()[0])
            if word_ids is None:
                self.connection.execute(
                    "INSERT OR IGNORE INTO candidate_population_words(population_id, word_id) SELECT ?, id FROM words",
                    (population_id,),
                )
            else:
                self.connection.executemany(
                    "INSERT OR IGNORE INTO candidate_population_words(population_id, word_id) VALUES (?, ?)",
                    ((population_id, word_id) for word_id in word_ids),
                )
            return population_id

    def active_word_ids(self, population_id: int) -> list[int]:
        return [int(row[0]) for row in self.connection.execute(
            "SELECT word_id FROM candidate_population_words WHERE population_id=? AND active=1 ORDER BY word_id",
            (population_id,),
        )]

    def create_session(
        self, name: str, population_id: int, policy: str, estimator: str, oracle: str, seed: int, config: dict[str, Any]
    ) -> int:
        self.connection.execute(
            "INSERT OR IGNORE INTO learning_sessions(name,population_id,policy,estimator,oracle,seed,config_json) VALUES (?,?,?,?,?,?,?)",
            (name, population_id, policy, estimator, oracle, seed, json.dumps(config, sort_keys=True)),
        )
        self.connection.commit()
        row = self.connection.execute("SELECT id FROM learning_sessions WHERE name=?", (name,)).fetchone()
        assert row is not None
        return int(row[0])

    def session(self, session_id: int) -> sqlite3.Row:
        row = self.connection.execute("SELECT * FROM learning_sessions WHERE id=?", (session_id,)).fetchone()
        if row is None:
            raise KeyError(f"unknown session {session_id}")
        return row

    def record_experiment(self, values: dict[str, Any]) -> None:
        with self.transaction():
            self.connection.execute(
                """INSERT INTO experiments(session_id,step,query_id,word_id,population_id,reason,policy,utility,input_sentence,judgment,cached,metadata_json)
                   VALUES (:session_id,:step,:query_id,:word_id,:population_id,:reason,:policy,:utility,:input_sentence,:judgment,:cached,:metadata_json)""",
                values,
            )
            self.connection.execute(
                "UPDATE learning_sessions SET step_count=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
                (values["step"], values["session_id"]),
            )

    def create_game(
        self, name: str, mode: str, population_id: int, policy: str, seed: int = 0,
        seed_query_id: int | None = None, target_word_id: int | None = None,
        config: dict[str, Any] | None = None,
    ) -> int:
        with self.transaction():
            cur = self.connection.execute(
                """INSERT INTO learning_games
                   (name,mode,seed,source_population_id,seed_query_id,target_word_id,policy,config_json)
                   VALUES (?,?,?,?,?,?,?,?)""",
                (name, mode, seed, population_id, seed_query_id, target_word_id, policy,
                 json.dumps(config or {}, sort_keys=True)),
            )
            game_id = int(cur.lastrowid)
            self.connection.execute(
                """INSERT INTO game_candidates(game_id,word_id)
                   SELECT ?,word_id FROM candidate_population_words
                   WHERE population_id=? AND active=1""", (game_id, population_id),
            )
        return game_id

    def game(self, game_id: int) -> sqlite3.Row:
        row = self.connection.execute("SELECT * FROM learning_games WHERE id=?", (game_id,)).fetchone()
        if row is None:
            raise KeyError(f"unknown game {game_id}")
        return row

    def game_candidate_count(self, game_id: int) -> int:
        return int(self.connection.execute(
            "SELECT COUNT(*) FROM game_candidates WHERE game_id=? AND active=1", (game_id,)
        ).fetchone()[0])

    def reconstructed_game_word_ids(self, game_id: int) -> list[int]:
        """Reconstruct active state from the immutable source population plus deltas."""
        row = self.game(game_id)
        return [int(item[0]) for item in self.connection.execute(
            """SELECT cpw.word_id FROM candidate_population_words cpw
               WHERE cpw.population_id=? AND cpw.active=1 AND NOT EXISTS (
                 SELECT 1 FROM game_candidate_deltas d
                 WHERE d.game_id=? AND d.word_id=cpw.word_id AND d.new_active=0)
               ORDER BY cpw.word_id""", (int(row["source_population_id"]), game_id),
        )]

