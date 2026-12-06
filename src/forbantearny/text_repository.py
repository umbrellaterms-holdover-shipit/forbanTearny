"""Shared, local-only, incremental text index. No models or external services."""
from contextlib import contextmanager
import json
import io
import os
from pathlib import Path
import random
import re
import sqlite3
import stat
import zipfile
from collections import Counter

from .language.corpus import WORD_PATTERN, WORD_RE, normalize_word

MAX_FILE = 256 * 1024 * 1024
CHUNK = 6000
MAX_EXPORT_MEMBER = 8 * 1024 ** 3
MAX_CONVERSATION_CHARS = 64 * 1024 ** 2
EXPORT_NAME = re.compile(r'conversations(?:[-_]\d+)?\.json$', re.IGNORECASE)
EXTENSIONS = {".txt", ".md", ".markdown", ".rst", ".org", ".text", ".csv", ".tsv",
              ".json", ".jsonl", ".xml", ".html", ".htm", ".log", ".zip", ".docx",
              ".py", ".java", ".js", ".ts", ".c", ".cpp", ".h", ".sql", ".tex"}
SKIP_DIRS = {"appdata", "windows", "program files", "program files (x86)",
             "node_modules", "venv", "env", "__pycache__", "build", "dist",
             "secrets", "credentials", "cache", "system volume information",
             "$recycle.bin", "models", "site-packages", "out"}
SCHEMA = """
CREATE TABLE IF NOT EXISTS sources(path TEXT PRIMARY KEY, root TEXT NOT NULL,
    mtime INTEGER NOT NULL, size INTEGER NOT NULL, passages INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS source_roots ON sources(root);
CREATE TABLE IF NOT EXISTS chunks(id INTEGER PRIMARY KEY, source TEXT NOT NULL,
    locator TEXT NOT NULL, body TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS chunk_sources ON chunks(source);
CREATE VIRTUAL TABLE IF NOT EXISTS chunk_fts USING fts5(body, content='chunks',
    content_rowid='id', tokenize='unicode61');
CREATE TRIGGER IF NOT EXISTS chunks_insert AFTER INSERT ON chunks BEGIN
    INSERT INTO chunk_fts(rowid,body) VALUES(new.id,new.body);
END;
CREATE TRIGGER IF NOT EXISTS chunks_delete AFTER DELETE ON chunks BEGIN
    INSERT INTO chunk_fts(chunk_fts,rowid,body) VALUES('delete',old.id,old.body);
END;
CREATE VIRTUAL TABLE IF NOT EXISTS vocabulary USING fts5vocab(chunk_fts,'row');
"""


def database_path():
    override = os.environ.get("FORBANTEARNY_TEXT_REPOSITORY")
    if override:
        return Path(override).expanduser().resolve()
    local = os.environ.get("LOCALAPPDATA") or os.environ.get("XDG_DATA_HOME")
    directory = Path(local) if local else Path.home() / ".local" / "share"
    return directory / "forbanTearny" / "text-repository.sqlite3"


@contextmanager
def database(path=None):
    path = Path(path or database_path())
    path.parent.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(path, timeout=5)
    db.row_factory = sqlite3.Row
    try:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(SCHEMA)
        yield db
    finally:
        db.close()


def eligible(path):
    name = path.name.lower()
    return (not name.startswith(".") and path.suffix.lower() in EXTENSIONS
            and not re.search(r"(^|[._-])(passwords?|credentials?|secrets?|tokens?|api[_-]?keys?)([._-]|$)", name))


def linked(path):
    try:
        info = path.lstat()
        return path.is_symlink() or bool(getattr(info, "st_file_attributes", 0) & 1024)
    except OSError:
        return True


def discover(root, on_error):
    if root.is_file():
        if eligible(root) and not linked(root):
            yield root
        return
    for folder, dirs, names in os.walk(root, followlinks=False, onerror=on_error):
        dirs[:] = [d for d in dirs if not d.startswith(".") and d.lower() not in SKIP_DIRS
                   and not linked(Path(folder) / d)]
        for name in names:
            path = Path(folder) / name
            if eligible(path) and not linked(path):
                yield path


def pieces(text):
    for start in range(0, len(text), CHUNK):
        part = text[start:start + CHUNK]
        if part.strip():
            yield part


def json_array(stream):
    """Stream a top-level JSON array one conversation at a time."""
    decoder = json.JSONDecoder()
    buffer = ""
    pos = 0
    eof = False

    def fill():
        nonlocal buffer, pos, eof
        buffer = buffer[pos:]
        pos = 0
        block = stream.read(65536)
        if not block:
            eof = True
        buffer += block
        if len(buffer) > MAX_CONVERSATION_CHARS:
            raise ValueError("Individual conversation exceeds 64 Mi characters")

    def peek():
        nonlocal pos
        while True:
            while pos < len(buffer) and buffer[pos].isspace():
                pos += 1
            if pos < len(buffer):
                return buffer[pos]
            if eof:
                return ""
            fill()

    if peek() != "[":
        raise ValueError("Expected a conversation JSON array")
    pos += 1
    if peek() == "]":
        pos += 1
    else:
        while True:
            if peek() != "{":
                raise ValueError("Expected a conversation object")
            while True:
                try:
                    item, end = decoder.raw_decode(buffer, pos)
                    pos = end
                    break
                except json.JSONDecodeError:
                    if eof:
                        raise
                    fill()
            yield item
            marker = peek()
            if marker == "]":
                pos += 1
                break
            if marker != ",":
                raise ValueError("Missing comma in conversation JSON array")
            pos += 1
    if peek():
        raise ValueError("Unexpected data after conversation JSON array")


def export_passages(stream, member):
    from .conversations import iter_export_messages
    for obj in json_array(stream):
        for cid, title, mid, role, text in iter_export_messages(obj):
            # SQLite cannot encode isolated UTF-16 surrogate code points.
            text = text.encode("utf-8", "replace").decode("utf-8")
            title = title.encode("utf-8", "replace").decode("utf-8")
            for i, part in enumerate(pieces(text), 1):
                yield f"{member} | {title[:300]} | conversation {cid} | message {mid} ({role}) / part {i}", part


def passages(path):
    suffix = path.suffix.lower()
    if suffix in (".zip", ".docx"):
        with zipfile.ZipFile(path) as archive:
            if suffix == ".docx":
                import xml.etree.ElementTree as ET
                member = archive.getinfo("word/document.xml")
                if member.file_size > 32 * 1024 * 1024:
                    raise ValueError("DOCX text XML exceeds 32 MiB")
                root = ET.fromstring(archive.read(member))
                ns = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
                text = "\n".join("".join(t.text or "" for t in p.iter(ns + "t"))
                                 for p in root.iter(ns + "p"))
                for i, part in enumerate(pieces(text), 1):
                    yield "part " + str(i), part
                return
            members = [m for m in archive.infolist() if m.filename.endswith("/canonical_corpus/messages.jsonl")
                       or m.filename == "canonical_corpus/messages.jsonl"]
            if not members:
                exports = [m for m in archive.infolist() if not m.is_dir()
                           and EXPORT_NAME.fullmatch(m.filename.rsplit("/", 1)[-1])]
                if not exports:
                    raise ValueError("ZIP has no recognized ChatGPT, Claude or Corpusinator conversation data")
                for member in sorted(exports, key=lambda m: m.filename):
                    if member.file_size > MAX_EXPORT_MEMBER:
                        raise ValueError("Conversation export member exceeds 8 GiB")
                    with archive.open(member) as raw, io.TextIOWrapper(raw, encoding="utf-8-sig") as stream:
                        yield from export_passages(stream, member.filename)
                return
            for member in members:
                if member.file_size > MAX_FILE:
                    raise ValueError("Canonical messages member exceeds 256 MiB")
                with archive.open(member) as stream:
                    line = 0
                    while True:
                        raw = stream.readline(8 * 1024 * 1024 + 1)
                        if not raw:
                            break
                        line += 1
                        if len(raw) > 8 * 1024 * 1024:
                            raise ValueError("Conversation record exceeds 8 MiB")
                        record = json.loads(raw)
                        if not isinstance(record, dict) or record.get("role") not in {"user", "assistant"}:
                            continue
                        text = record.get("text")
                        if isinstance(text, str):
                            for i, part in enumerate(pieces(text), 1):
                                yield f"{member.filename}:{line}/{i} ({record['role']})", part
            return
    if EXPORT_NAME.fullmatch(path.name):
        with path.open("r", encoding="utf-8-sig") as stream:
            yield from export_passages(stream, path.name)
        return
    with path.open("rb") as raw:
        probe = raw.read(4096)
    encoding = "utf-16" if probe.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"
    if encoding != "utf-16" and b"\x00" in probe:
        raise ValueError("Binary file")
    with path.open("r", encoding=encoding, errors="strict") as stream:
        pending = ""
        number = 0
        while True:
            block = stream.read(CHUNK)
            if not block:
                break
            pending += block
            while len(pending) >= CHUNK:
                cut = pending.rfind(" ", CHUNK // 2, CHUNK)
                if cut < 0:
                    cut = pending.rfind("\n", CHUNK // 2, CHUNK)
                cut = cut + 1 if cut >= 0 else CHUNK
                part, pending = pending[:cut], pending[cut:]
                number += 1
                if part.strip():
                    yield f"part {number}", part
        if pending.strip():
            yield f"part {number+1}", pending


class ScanCancelled(Exception):
    pass


def scan(root, path=None, report=lambda **kwargs: None, cancelled=lambda: False):
    root = Path(root).expanduser().absolute()
    if linked(root):
        raise ValueError("Choose a real file or folder, not a symlink/junction")
    root = root.resolve(strict=True)
    if not root.is_dir() and not root.is_file():
        raise ValueError("Choose a local folder or text file")
    counts = dict(found=0, indexed=0, unchanged=0, skipped=0, errors=0)
    def problem(exc):
        counts["errors"] += 1
        report(last_error=str(exc)[:500], **counts)
    with database(path) as db:
        for item in discover(root, problem):
            if cancelled():
                break
            counts["found"] += 1
            report(current=str(item), **counts)
            try:
                info = item.stat()
                limit = MAX_EXPORT_MEMBER if item.suffix.lower() == ".zip" or EXPORT_NAME.fullmatch(item.name) else MAX_FILE
                if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= limit:
                    counts["skipped"] += 1
                    continue
                key = str(item.resolve())
                previous = db.execute("SELECT mtime,size FROM sources WHERE path=?", (key,)).fetchone()
                if previous and tuple(previous) == (info.st_mtime_ns, info.st_size):
                    counts["unchanged"] += 1
                    continue
                # Each source is replaced atomically; cancellation preserves its old version.
                with db:
                    db.execute("DELETE FROM chunks WHERE source=?", (key,))
                    n = 0
                    for locator, body in passages(item):
                        if cancelled():
                            raise ScanCancelled()
                        db.execute("INSERT INTO chunks(source,locator,body) VALUES(?,?,?)", (key, locator, body))
                        n += 1
                    current = item.stat()
                    if (current.st_mtime_ns, current.st_size) != (info.st_mtime_ns, info.st_size):
                        raise ValueError("File changed during scan")
                    db.execute("INSERT OR REPLACE INTO sources VALUES(?,?,?,?,?)",
                               (key, str(root), info.st_mtime_ns, info.st_size, n))
                counts["indexed"] += 1
            except ScanCancelled:
                break
            except (OSError, ValueError, RuntimeError, TypeError, AttributeError, KeyError, zipfile.BadZipFile, sqlite3.Error) as exc:
                problem(f"{item}: {exc}")
            report(**counts)
    report(current="", **counts)
    return counts


def stats(path=None):
    with database(path) as db:
        row = db.execute("SELECT count(*) AS files,coalesce(sum(passages),0) AS passages,"
                         "coalesce(sum(size),0) AS source_bytes FROM sources").fetchone()
        roots = [dict(r) for r in db.execute("SELECT root,count(*) AS files FROM sources GROUP BY root ORDER BY root LIMIT 100")]
        return {**dict(row), "roots": roots, "database": str(path or database_path())}


def forget(root, path=None):
    with database(path) as db, db:
        db.execute("DELETE FROM chunks WHERE source IN (SELECT path FROM sources WHERE root=?)", (root,))
        db.execute("DELETE FROM sources WHERE root=?", (root,))
    return stats(path)


def query_expression(query):
    if not isinstance(query, str) or len(query) > 1000:
        raise ValueError("Search must contain at most 1000 characters")
    # Literal AND of words, with quoted phrases retained; never expose FTS syntax.
    terms = re.findall(r'"([^"]+)"|([^\s"]+)', query)
    quoted = []
    for phrase, term in terms[:32]:
        value = phrase or term
        if any(c.isalnum() for c in value):
            quoted.append('"' + value.replace('"', '""') + '"')
    return " AND ".join(quoted)


def search(query, limit=30, path=None):
    limit = max(1, min(50, int(limit)))
    expression = query_expression(query)
    with database(path) as db:
        if expression:
            rows = db.execute("""SELECT c.id,c.source,c.locator,
              snippet(chunk_fts,0,'[',']',' … ',35) AS preview
              FROM chunk_fts JOIN chunks c ON c.id=chunk_fts.rowid
              WHERE chunk_fts MATCH ? ORDER BY rank LIMIT ?""", (expression, limit))
        else:
            rows = db.execute("SELECT id,source,locator,substr(body,1,350) AS preview FROM chunks ORDER BY id DESC LIMIT ?", (limit,))
        return [dict(row) for row in rows]


def passage(identifier, path=None):
    with database(path) as db:
        row = db.execute("SELECT id,source,locator,body FROM chunks WHERE id=?", (int(identifier),)).fetchone()
        if row is None:
            raise ValueError("Passage no longer exists; search again")
        return dict(row)


def words(query="", count=24, path=None):
    count = max(1, min(32, int(count)))
    expression = query_expression(query)
    rng = random.Random()
    with database(path) as db:
        if expression:
            rows = db.execute("""SELECT c.body FROM chunk_fts JOIN chunks c ON c.id=chunk_fts.rowid
                WHERE chunk_fts MATCH ? ORDER BY rank LIMIT 64""", (expression,))
            terms = Counter(normalize_word(m.group()) for row in rows for m in re.finditer(WORD_PATTERN, row[0]))
            candidates = [term for term in terms if 2 <= len(term) <= 40]
        else:
            candidates = [r[0] for r in db.execute(
                "SELECT term FROM vocabulary WHERE length(term) BETWEEN 2 AND 40 ORDER BY random() LIMIT ?", (count * 16,))
                if WORD_RE.fullmatch(r[0])]
        return rng.sample(candidates, min(count, len(candidates)))
, re.IGNORECASE)
EXTENSIONS = {".txt", ".md", ".markdown", ".rst", ".org", ".text", ".csv", ".tsv",
              ".json", ".jsonl", ".xml", ".html", ".htm", ".log", ".zip", ".docx",
              ".py", ".java", ".js", ".ts", ".c", ".cpp", ".h", ".sql", ".tex"}
SKIP_DIRS = {"appdata", "windows", "program files", "program files (x86)",
             "node_modules", "venv", "env", "__pycache__", "build", "dist",
             "secrets", "credentials", "cache", "system volume information",
             "$recycle.bin", "models", "site-packages", "out"}
SCHEMA = """
CREATE TABLE IF NOT EXISTS sources(path TEXT PRIMARY KEY, root TEXT NOT NULL,
    mtime INTEGER NOT NULL, size INTEGER NOT NULL, passages INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS source_roots ON sources(root);
CREATE TABLE IF NOT EXISTS chunks(id INTEGER PRIMARY KEY, source TEXT NOT NULL,
    locator TEXT NOT NULL, body TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS chunk_sources ON chunks(source);
CREATE VIRTUAL TABLE IF NOT EXISTS chunk_fts USING fts5(body, content='chunks',
    content_rowid='id', tokenize='unicode61');
CREATE TRIGGER IF NOT EXISTS chunks_insert AFTER INSERT ON chunks BEGIN
    INSERT INTO chunk_fts(rowid,body) VALUES(new.id,new.body);
END;
CREATE TRIGGER IF NOT EXISTS chunks_delete AFTER DELETE ON chunks BEGIN
    INSERT INTO chunk_fts(chunk_fts,rowid,body) VALUES('delete',old.id,old.body);
END;
CREATE VIRTUAL TABLE IF NOT EXISTS vocabulary USING fts5vocab(chunk_fts,'row');
"""


def database_path():
    override = os.environ.get("FORBANTEARNY_TEXT_REPOSITORY")
    if override:
        return Path(override).expanduser().resolve()
    local = os.environ.get("LOCALAPPDATA") or os.environ.get("XDG_DATA_HOME")
    directory = Path(local) if local else Path.home() / ".local" / "share"
    return directory / "forbanTearny" / "text-repository.sqlite3"


@contextmanager
def database(path=None):
    path = Path(path or database_path())
    path.parent.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(path, timeout=5)
    db.row_factory = sqlite3.Row
    try:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(SCHEMA)
        yield db
    finally:
        db.close()


def eligible(path):
    name = path.name.lower()
    return (not name.startswith(".") and path.suffix.lower() in EXTENSIONS
            and not re.search(r"(^|[._-])(passwords?|credentials?|secrets?|tokens?|api[_-]?keys?)([._-]|$)", name))


def linked(path):
    try:
        info = path.lstat()
        return path.is_symlink() or bool(getattr(info, "st_file_attributes", 0) & 1024)
    except OSError:
        return True


def discover(root, on_error):
    if root.is_file():
        if eligible(root) and not linked(root):
            yield root
        return
    for folder, dirs, names in os.walk(root, followlinks=False, onerror=on_error):
        dirs[:] = [d for d in dirs if not d.startswith(".") and d.lower() not in SKIP_DIRS
                   and not linked(Path(folder) / d)]
        for name in names:
            path = Path(folder) / name
            if eligible(path) and not linked(path):
                yield path


def pieces(text):
    for start in range(0, len(text), CHUNK):
        part = text[start:start + CHUNK]
        if part.strip():
            yield part


def passages(path):
    suffix = path.suffix.lower()
    if suffix in (".zip", ".docx"):
        with zipfile.ZipFile(path) as archive:
            if suffix == ".docx":
                import xml.etree.ElementTree as ET
                member = archive.getinfo("word/document.xml")
                if member.file_size > 32 * 1024 * 1024:
                    raise ValueError("DOCX text XML exceeds 32 MiB")
                root = ET.fromstring(archive.read(member))
                ns = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
                text = "\n".join("".join(t.text or "" for t in p.iter(ns + "t"))
                                 for p in root.iter(ns + "p"))
                for i, part in enumerate(pieces(text), 1):
                    yield "part " + str(i), part
                return
            members = [m for m in archive.infolist() if m.filename.endswith("/canonical_corpus/messages.jsonl")
                       or m.filename == "canonical_corpus/messages.jsonl"]
            if not members:
                raise ValueError("ZIP has no Corpusinator canonical messages.jsonl")
            for member in members:
                if member.file_size > MAX_FILE:
                    raise ValueError("Canonical messages member exceeds 256 MiB")
                with archive.open(member) as stream:
                    line = 0
                    while True:
                        raw = stream.readline(8 * 1024 * 1024 + 1)
                        if not raw:
                            break
                        line += 1
                        if len(raw) > 8 * 1024 * 1024:
                            raise ValueError("Conversation record exceeds 8 MiB")
                        record = json.loads(raw)
                        if not isinstance(record, dict) or record.get("role") not in {"user", "assistant"}:
                            continue
                        text = record.get("text")
                        if isinstance(text, str):
                            for i, part in enumerate(pieces(text), 1):
                                yield f"{member.filename}:{line}/{i} ({record['role']})", part
            return
    with path.open("rb") as raw:
        probe = raw.read(4096)
    encoding = "utf-16" if probe.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"
    if encoding != "utf-16" and b"\x00" in probe:
        raise ValueError("Binary file")
    with path.open("r", encoding=encoding, errors="strict") as stream:
        pending = ""
        number = 0
        while True:
            block = stream.read(CHUNK)
            if not block:
                break
            pending += block
            while len(pending) >= CHUNK:
                cut = pending.rfind(" ", CHUNK // 2, CHUNK)
                if cut < 0:
                    cut = pending.rfind("\n", CHUNK // 2, CHUNK)
                cut = cut + 1 if cut >= 0 else CHUNK
                part, pending = pending[:cut], pending[cut:]
                number += 1
                if part.strip():
                    yield f"part {number}", part
        if pending.strip():
            yield f"part {number+1}", pending


class ScanCancelled(Exception):
    pass


def scan(root, path=None, report=lambda **kwargs: None, cancelled=lambda: False):
    root = Path(root).expanduser().absolute()
    if linked(root):
        raise ValueError("Choose a real file or folder, not a symlink/junction")
    root = root.resolve(strict=True)
    if not root.is_dir() and not root.is_file():
        raise ValueError("Choose a local folder or text file")
    counts = dict(found=0, indexed=0, unchanged=0, skipped=0, errors=0)
    def problem(exc):
        counts["errors"] += 1
        report(last_error=str(exc)[:500], **counts)
    with database(path) as db:
        for item in discover(root, problem):
            if cancelled():
                break
            counts["found"] += 1
            report(current=str(item), **counts)
            try:
                info = item.stat()
                if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= MAX_FILE:
                    counts["skipped"] += 1
                    continue
                key = str(item.resolve())
                previous = db.execute("SELECT mtime,size FROM sources WHERE path=?", (key,)).fetchone()
                if previous and tuple(previous) == (info.st_mtime_ns, info.st_size):
                    counts["unchanged"] += 1
                    continue
                # Each source is replaced atomically; cancellation preserves its old version.
                with db:
                    db.execute("DELETE FROM chunks WHERE source=?", (key,))
                    n = 0
                    for locator, body in passages(item):
                        if cancelled():
                            raise ScanCancelled()
                        db.execute("INSERT INTO chunks(source,locator,body) VALUES(?,?,?)", (key, locator, body))
                        n += 1
                    current = item.stat()
                    if (current.st_mtime_ns, current.st_size) != (info.st_mtime_ns, info.st_size):
                        raise ValueError("File changed during scan")
                    db.execute("INSERT OR REPLACE INTO sources VALUES(?,?,?,?,?)",
                               (key, str(root), info.st_mtime_ns, info.st_size, n))
                counts["indexed"] += 1
            except ScanCancelled:
                break
            except (OSError, ValueError, RuntimeError, zipfile.BadZipFile, sqlite3.Error) as exc:
                problem(f"{item}: {exc}")
            report(**counts)
    report(current="", **counts)
    return counts


def stats(path=None):
    with database(path) as db:
        row = db.execute("SELECT count(*) AS files,coalesce(sum(passages),0) AS passages,"
                         "coalesce(sum(size),0) AS source_bytes FROM sources").fetchone()
        roots = [dict(r) for r in db.execute("SELECT root,count(*) AS files FROM sources GROUP BY root ORDER BY root LIMIT 100")]
        return {**dict(row), "roots": roots, "database": str(path or database_path())}


def forget(root, path=None):
    with database(path) as db, db:
        db.execute("DELETE FROM chunks WHERE source IN (SELECT path FROM sources WHERE root=?)", (root,))
        db.execute("DELETE FROM sources WHERE root=?", (root,))
    return stats(path)


def query_expression(query):
    if not isinstance(query, str) or len(query) > 1000:
        raise ValueError("Search must contain at most 1000 characters")
    # Literal AND of words, with quoted phrases retained; never expose FTS syntax.
    terms = re.findall(r'"([^"]+)"|([^\s"]+)', query)
    quoted = []
    for phrase, term in terms[:32]:
        value = phrase or term
        if any(c.isalnum() for c in value):
            quoted.append('"' + value.replace('"', '""') + '"')
    return " AND ".join(quoted)


def search(query, limit=30, path=None):
    limit = max(1, min(50, int(limit)))
    expression = query_expression(query)
    with database(path) as db:
        if expression:
            rows = db.execute("""SELECT c.id,c.source,c.locator,
              snippet(chunk_fts,0,'[',']',' … ',35) AS preview
              FROM chunk_fts JOIN chunks c ON c.id=chunk_fts.rowid
              WHERE chunk_fts MATCH ? ORDER BY rank LIMIT ?""", (expression, limit))
        else:
            rows = db.execute("SELECT id,source,locator,substr(body,1,350) AS preview FROM chunks ORDER BY id DESC LIMIT ?", (limit,))
        return [dict(row) for row in rows]


def passage(identifier, path=None):
    with database(path) as db:
        row = db.execute("SELECT id,source,locator,body FROM chunks WHERE id=?", (int(identifier),)).fetchone()
        if row is None:
            raise ValueError("Passage no longer exists; search again")
        return dict(row)


def words(query="", count=24, path=None):
    count = max(1, min(32, int(count)))
    expression = query_expression(query)
    rng = random.Random()
    with database(path) as db:
        if expression:
            rows = db.execute("""SELECT c.body FROM chunk_fts JOIN chunks c ON c.id=chunk_fts.rowid
                WHERE chunk_fts MATCH ? ORDER BY rank LIMIT 64""", (expression,))
            terms = Counter(normalize_word(m.group()) for row in rows for m in re.finditer(WORD_PATTERN, row[0]))
            candidates = [term for term in terms if 2 <= len(term) <= 40]
        else:
            candidates = [r[0] for r in db.execute(
                "SELECT term FROM vocabulary WHERE length(term) BETWEEN 2 AND 40 ORDER BY random() LIMIT ?", (count * 16,))
                if WORD_RE.fullmatch(r[0])]
        return rng.sample(candidates, min(count, len(candidates)))
