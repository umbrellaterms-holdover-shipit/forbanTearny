"""Deterministic, text-only access to the FlowText workspace."""
from __future__ import annotations

import hashlib
import os
import re
import tempfile
from dataclasses import dataclass
from pathlib import Path, PurePosixPath, PureWindowsPath

from flowtext.config import WORKSPACE_DIR


WORKSPACE_ROOT = Path(os.environ.get("FLOWTEXT_WORKSPACE", WORKSPACE_DIR))
MAX_TEXT_BYTES = 5 * 1024 * 1024


class WorkspaceError(ValueError):
    pass


def _relative_text(value: object, *, allow_glob: bool = False) -> str:
    if not isinstance(value, str):
        raise WorkspaceError("workspace path must be text")
    raw = value.strip().replace("\\", "/")
    if not raw:
        return "." if allow_glob else ""
    posix, windows = PurePosixPath(raw), PureWindowsPath(raw)
    if posix.is_absolute() or windows.is_absolute() or windows.drive or raw.startswith("//"):
        raise WorkspaceError(f"absolute workspace path is not allowed: {value}")
    if any(part == ".." for part in posix.parts):
        raise WorkspaceError(f"workspace path traversal is not allowed: {value}")
    if not allow_glob and any(ch in raw for ch in "*?[]"):
        raise WorkspaceError(f"globs are not allowed here: {value}")
    return raw.rstrip("/") or "."


def _inside_root(path: Path, root: Path) -> Path:
    root = root.resolve()
    resolved = path.resolve(strict=False)
    try:
        resolved.relative_to(root)
    except ValueError:
        raise WorkspaceError(f"workspace path escapes the configured root: {path}") from None
    return resolved


def _configured_root(root: Path | None) -> Path:
    return Path(root) if root is not None else WORKSPACE_ROOT


def resolve_workspace_path(value: object, *, root: Path | None = None) -> Path:
    root = _configured_root(root)
    relative = _relative_text(value)
    return _inside_root(root / relative, root)


def _reject_symlink(path: Path, root: Path) -> None:
    root = root.resolve()
    current = root
    try:
        parts = path.resolve(strict=False).relative_to(root).parts
    except ValueError:
        raise WorkspaceError(f"workspace path escapes the configured root: {path}") from None
    for part in parts:
        current = current / part
        if current.is_symlink():
            raise WorkspaceError(f"symbolic links are not allowed in workspace paths: {current.relative_to(root).as_posix()}")


def _read_bytes(path: Path) -> bytes:
    try:
        size = path.stat().st_size
    except FileNotFoundError:
        raise WorkspaceError(f"workspace file does not exist: {path.name}") from None
    if not path.is_file():
        raise WorkspaceError(f"workspace path is not a file: {path.name}")
    if size > MAX_TEXT_BYTES:
        raise WorkspaceError(f"workspace file exceeds the {MAX_TEXT_BYTES}-byte text limit: {path.name}")
    data = path.read_bytes()
    if b"\0" in data:
        raise WorkspaceError(f"workspace file is binary: {path.name}")
    return data


def read_text_file(path: Path) -> str:
    data = _read_bytes(path)
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        raise WorkspaceError(f"workspace file is not valid UTF-8 text: {path.name}") from None


def _matches(spec: object, root: Path, *, files_only: bool = False) -> list[Path]:
    relative = _relative_text(spec, allow_glob=True)
    root = root.resolve()
    root.mkdir(parents=True, exist_ok=True)
    has_glob = any(ch in relative for ch in "*?[")
    candidate = _inside_root(root / relative, root)
    if not has_glob and candidate.is_dir():
        found = list(candidate.rglob("*"))
    elif not has_glob:
        found = [candidate] if candidate.exists() else []
    else:
        found = list(root.glob(relative))
    checked = []
    for path in found:
        _reject_symlink(path, root)
        safe = _inside_root(path, root)
        if not files_only or safe.is_file():
            checked.append(safe)
    return sorted(set(checked), key=lambda path: path.relative_to(root).as_posix())


def list_workspace(spec: object, *, root: Path | None = None) -> str:
    root = _configured_root(root)
    root = root.resolve()
    paths = _matches(spec, root)
    return "\n".join(path.relative_to(root).as_posix() + ("/" if path.is_dir() else "") for path in paths)


def read_workspace(path_value: object, start_value: object = "", end_value: object = "", *, root: Path | None = None) -> str:
    root = _configured_root(root)
    root = root.resolve()
    path = resolve_workspace_path(path_value, root=root)
    _reject_symlink(path, root)
    text = read_text_file(path)
    lines = text.splitlines()
    if not lines and not str(start_value).strip() and not str(end_value).strip():
        return f"FILE {path.relative_to(root).as_posix()}"
    try:
        start = int(start_value) if str(start_value).strip() else 1
        end = int(end_value) if str(end_value).strip() else len(lines)
    except (TypeError, ValueError):
        raise WorkspaceError("start and end must be positive line numbers") from None
    if start < 1 or end < start or end > len(lines):
        raise WorkspaceError(f"invalid line range {start}-{end}; file has {len(lines)} lines")
    relative = path.relative_to(root).as_posix()
    body = "\n".join(f"{number} | {lines[number - 1]}" for number in range(start, end + 1))
    return f"FILE {relative}\n{body}"


def find_workspace(query: object, spec: object, *, root: Path | None = None) -> str:
    if not isinstance(query, str) or not query:
        raise WorkspaceError("query must be non-empty text")
    root = _configured_root(root).resolve()
    results = []
    for path in _matches(spec or "**/*", root, files_only=True):
        text = read_text_file(path)
        relative = path.relative_to(root).as_posix()
        for line_number, line in enumerate(text.splitlines(), 1):
            start = 0
            while True:
                column = line.find(query, start)
                if column < 0:
                    break
                results.append(f"{relative}:{line_number}:{column + 1}:{line}")
                start = column + max(1, len(query))
    return "\n".join(results)


def write_workspace(path_value: object, mode_value: object, content: object, *, root: Path | None = None) -> str:
    if not isinstance(content, str):
        raise WorkspaceError("content must be text")
    mode = str(mode_value).strip().upper()
    if mode not in {"CREATE", "REPLACE", "APPEND"}:
        raise WorkspaceError("mode must be CREATE, REPLACE, or APPEND")
    root = _configured_root(root).resolve()
    root.mkdir(parents=True, exist_ok=True)
    path = resolve_workspace_path(path_value, root=root)
    _reject_symlink(path, root)
    if mode == "CREATE" and path.exists():
        raise WorkspaceError(f"CREATE refuses to overwrite existing file: {path.relative_to(root).as_posix()}")
    if mode in {"REPLACE", "APPEND"} and not path.is_file():
        raise WorkspaceError(f"{mode} requires an existing file: {path.relative_to(root).as_posix()}")
    encoded = content.encode("utf-8")
    existing_size = path.stat().st_size if path.exists() else 0
    if len(encoded) + (existing_size if mode == "APPEND" else 0) > MAX_TEXT_BYTES:
        raise WorkspaceError(f"write would exceed the {MAX_TEXT_BYTES}-byte text limit")
    path.parent.mkdir(parents=True, exist_ok=True)
    _reject_symlink(path.parent, root)
    if mode == "APPEND":
        with path.open("a", encoding="utf-8", newline="") as handle:
            handle.write(content)
    elif mode == "CREATE":
        with path.open("x", encoding="utf-8", newline="") as handle:
            handle.write(content)
    else:
        _atomic_write(path, content)
    return f"{mode} {path.relative_to(root).as_posix()} ({len(encoded)} bytes)"


def _atomic_write(path: Path, content: str) -> None:
    fd, temp_name = tempfile.mkstemp(prefix=f".{path.name}.", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="") as handle:
            handle.write(content)
        os.replace(temp_name, path)
    except Exception:
        try:
            os.unlink(temp_name)
        except FileNotFoundError:
            pass
        raise


def workspace_revision(*, root: Path | None = None) -> str:
    root = _configured_root(root)
    root = root.resolve()
    root.mkdir(parents=True, exist_ok=True)
    digest = hashlib.sha256()
    for path in _matches("**/*", root, files_only=True):
        relative = path.relative_to(root).as_posix().encode("utf-8")
        data = _read_bytes(path)
        digest.update(len(relative).to_bytes(8, "big")); digest.update(relative)
        digest.update(len(data).to_bytes(8, "big")); digest.update(data)
    return digest.hexdigest()


@dataclass
class _FilePatch:
    path: str
    hunks: list[tuple[int, int, int, int, list[str]]]


_HUNK = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@(?: .*)?\n?$")


def _header_path(line: str) -> str:
    value = line[4:].rstrip("\r\n").split("\t", 1)[0]
    if value.startswith("a/") or value.startswith("b/"):
        value = value[2:]
    return _relative_text(value)


def parse_unified_diff(patch: str) -> list[_FilePatch]:
    if not isinstance(patch, str) or not patch.strip():
        raise WorkspaceError("patch must be non-empty unified diff text")
    lines = patch.splitlines(keepends=True)
    files, i = [], 0
    while i < len(lines):
        if not lines[i].startswith("--- "):
            raise WorkspaceError(f"expected '---' file header at patch line {i + 1}")
        old_path = _header_path(lines[i]); i += 1
        if i >= len(lines) or not lines[i].startswith("+++ "):
            raise WorkspaceError(f"expected '+++' file header at patch line {i + 1}")
        new_path = _header_path(lines[i]); i += 1
        if old_path != new_path:
            raise WorkspaceError("renames, file creation, and file deletion are not supported by workspace patches")
        hunks = []
        while i < len(lines) and not lines[i].startswith("--- "):
            match = _HUNK.match(lines[i])
            if not match:
                raise WorkspaceError(f"expected hunk header at patch line {i + 1}")
            old_start, old_count, new_start, new_count = (int(match.group(1)), int(match.group(2) or 1), int(match.group(3)), int(match.group(4) or 1))
            i += 1; body = []
            while i < len(lines) and not lines[i].startswith(("@@ ", "--- ")):
                if lines[i].startswith("\\ No newline at end of file"):
                    raise WorkspaceError("'No newline at end of file' patches are not supported")
                if not lines[i] or lines[i][0] not in " +-":
                    raise WorkspaceError(f"invalid hunk line at patch line {i + 1}")
                body.append(lines[i]); i += 1
            seen_old = sum(line[0] in " -" for line in body)
            seen_new = sum(line[0] in " +" for line in body)
            if (seen_old, seen_new) != (old_count, new_count):
                raise WorkspaceError(f"hunk counts do not match header for {old_path}")
            hunks.append((old_start, old_count, new_start, new_count, body))
        if not hunks:
            raise WorkspaceError(f"patch for {old_path} contains no hunks")
        files.append(_FilePatch(old_path, hunks))
    if len({item.path for item in files}) != len(files):
        raise WorkspaceError("each workspace file may appear only once per patch")
    return files


def _apply_file_patch(original: str, item: _FilePatch) -> str:
    newline = "\r\n" if "\r\n" in original else "\n"
    trailing_newline = original.endswith(("\n", "\r"))
    source = original.splitlines()
    output, cursor, new_cursor = [], 0, 0
    for old_start, _old_count, new_start, _new_count, body in item.hunks:
        target = old_start - 1
        if target < cursor or new_start - 1 != new_cursor + (target - cursor):
            raise WorkspaceError(f"overlapping or inconsistent hunks for {item.path}")
        output.extend(source[cursor:target]); new_cursor += target - cursor; cursor = target
        for diff_line in body:
            marker, text = diff_line[0], diff_line[1:].rstrip("\r\n")
            if marker in " -":
                if cursor >= len(source) or source[cursor] != text:
                    raise WorkspaceError(f"patch context does not match {item.path} at line {cursor + 1}")
                if marker == " ":
                    output.append(source[cursor]); new_cursor += 1
                cursor += 1
            elif marker == "+":
                output.append(text); new_cursor += 1
    output.extend(source[cursor:])
    rendered = newline.join(output)
    return rendered + newline if trailing_newline else rendered


def apply_workspace_patch(patch: str, base_revision: str, *, root: Path | None = None) -> str:
    root = _configured_root(root)
    actual = workspace_revision(root=root)
    if not isinstance(base_revision, str) or not base_revision:
        raise WorkspaceError("base workspace revision is required")
    if base_revision != actual:
        raise WorkspaceError(f"workspace revision mismatch: expected {base_revision}, actual {actual}")
    root = root.resolve()
    changes = []
    for item in parse_unified_diff(patch):
        path = resolve_workspace_path(item.path, root=root); _reject_symlink(path, root)
        original = read_text_file(path)
        changes.append((path, _apply_file_patch(original, item)))
    # Every patch is validated before the first replacement. Each replacement is atomic.
    for path, content in changes:
        _atomic_write(path, content)
    return workspace_revision(root=root)
