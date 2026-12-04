"""Automatically pull immutable forbanTearny builds; Drive wins conflicts; no prompts or backup copies."""

import base64
import zlib
import hashlib
import io
import json
import os
import re
import stat
import tempfile
import zipfile
from pathlib import Path, PurePosixPath

# Configuration (no command-line arguments)
START_DIRECTORY = None  # None: script directory, then working directory
DRIVE_BUILDS = "C:\\Users\\Admin\\Downloads\\builds"     # Example: r"G:\My Drive\forbanTearny\builds"
PREVIEW_ONLY = False    # Apply automatically; True prints the plan without changing files
# The inventory shows these generated build records are absent locally.
FIRST_SYNC_RESTORE = {"BUILD_MANIFEST.json", "CHANGELOG.md"}
STATE_DIRECTORY = ".apex-ignore/forbantearny-sync"


def digest(data):
    return hashlib.sha256(data).hexdigest()


def find_root():
    starts = [Path(START_DIRECTORY)] if START_DIRECTORY else [Path(__file__).parent, Path.cwd()]
    for start in starts:
        start = start.expanduser().resolve()
        for directory in (start, *start.parents):
            if (directory / "pyproject.toml").is_file():
                return directory
    raise RuntimeError("No pyproject.toml found above the starting directory.")


def find_builds():
    if DRIVE_BUILDS is not None:
        return Path(DRIVE_BUILDS).expanduser().resolve(strict=True)
    candidates = [Path(f"{letter}:/My Drive/forbanTearny/builds") for letter in "DEFGHIJKLMNOPQRSTUVWXYZ"]
    candidates += [Path.home() / "Google Drive" / "My Drive" / "forbanTearny" / "builds",
                   Path.home() / "Google Drive" / "forbanTearny" / "builds"]
    found = {p.resolve() for p in candidates if p.is_dir()}
    if len(found) != 1:
        raise RuntimeError("Set DRIVE_BUILDS to the local Google Drive builds folder (or a folder containing downloaded numbered archives).")
    return found.pop()


def safe_relative(name):
    p = PurePosixPath(name)
    if (not name or p.is_absolute() or p.as_posix() != name or "\\" in name
            or any(part in {".", ".."} or part.endswith((" ", "."))
                   or any(c in part for c in ':<>"|?*')
                   or any(ord(c) < 32 for c in part)
                   or re.fullmatch(r"(?i)(con|prn|aux|nul|com[1-9¹²³]|lpt[1-9¹²³])(?:\..*)?", part)
                   for part in p.parts)):
        raise RuntimeError(f"Unsafe archive path: {name!r}")
    return p


def linked(path):
    # Windows reparse points include junctions. Never traverse them in the workspace.
    try:
        s = path.lstat()
    except FileNotFoundError:
        return False
    return stat.S_ISLNK(s.st_mode) or bool(getattr(s, "st_file_attributes", 0) & 0x400)


def workspace_path(root, name):
    p = root
    for part in safe_relative(name).parts:
        p = p / part
        if linked(p):
            raise RuntimeError(f"Refusing linked/reparse-point workspace path: {p}")
    return p


def read_build(path, number):
    raw = path.read_bytes()
    files = {}
    seen = {}
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        if z.testzip() is not None:
            raise RuntimeError(f"ZIP CRC failure: {path}")
        markers = [e.filename for e in z.infolist()
                   if not e.is_dir() and PurePosixPath(e.filename).name == 'pyproject.toml'
                   and (str(PurePosixPath(e.filename).parent / 'BUILD_MANIFEST.json') in z.namelist())]
        if len(markers) != 1:
            raise RuntimeError(f"Expected one project root in {path}")
        prefix = markers[0][:-len('pyproject.toml')]
        if prefix:
            safe_relative(prefix.rstrip('/'))
        for entry in z.infolist():
            if not entry.filename.startswith(prefix):
                raise RuntimeError(f"Unexpected archive layout: {entry.filename}")
            name = entry.filename[len(prefix):].rstrip("/")
            if not name and entry.is_dir():
                continue
            p = safe_relative(name)
            for parent in (p, *p.parents):
                if parent == PurePosixPath('.'):
                    continue
                k = parent.as_posix().casefold()
                previous = seen.setdefault(k, parent.as_posix())
                if previous != parent.as_posix():
                    raise RuntimeError(f"Case collision: {previous} / {parent}")
            if entry.is_dir():
                continue
            if name in files or stat.S_ISLNK(entry.external_attr >> 16):
                raise RuntimeError(f"Duplicate or linked archive member: {name}")
            if p.parts[0].casefold() in {'.git', '.apex-ignore', 'apex-ignore', 'models', 'var', '.venv', 'venv', 'secrets', 'data'} or any(x.casefold()=='.git' for x in p.parts):
                raise RuntimeError(f"Unexpected protected/local resource in source build: {name}")
            files[name] = z.read(entry)
    for name in files:
        if any(p.as_posix() in files for p in PurePosixPath(name).parents):
            raise RuntimeError(f"Archive file/directory collision: {name}")
    if 'pyproject.toml' not in files or 'BUILD_MANIFEST.json' not in files:
        raise RuntimeError(f'Missing project markers: {path}')
    manifest = json.loads(files['BUILD_MANIFEST.json'])
    if manifest['build'] != number:
        raise RuntimeError(f"Manifest mismatch: {path}")
    return files, manifest, digest(raw)


def latest_build(folder):
    paths = {}
    for path in folder.iterdir():
        match = re.fullmatch(r"build-(\d{4,})\.zip", path.name, re.I)
        if match:
            n = int(match.group(1))
            if n in paths or path.name != f"build-{n:04d}.zip":
                raise RuntimeError(f"Ambiguous build filename: {path.name}")
            paths[n] = path
        elif re.match(r"build-\d+.*\.zip$", path.name, re.I):
            raise RuntimeError(f"Potential conflicting build: {path.name}")
    if not paths:
        raise RuntimeError("No numbered build ZIP found.")
    number = max(paths)
    files, manifest, sha = read_build(paths[number], number)
    return files, manifest, sha, number


def load_baseline(state_path, folder, target, number, sha):
    if not state_path.exists():
        return json.loads(zlib.decompress(base64.b64decode(INITIAL_BASELINE)))
    state = json.loads(state_path.read_text(encoding='utf-8'))
    if state['build'] > number:
        raise RuntimeError('Latest available archive is older than the installed build.')
    if state['build'] == number and state['sha256'] != sha:
        raise RuntimeError('Installed build hash differs from Drive. Stop.')
    if 'files' not in state:
        # One-time migration of the earlier sync script's hash-only state.
        if state['build'] == number:
            old, old_sha = target, sha
        else:
            previous = folder / f"build-{state['build']:04d}.zip"
            if not previous.is_file():
                raise RuntimeError(f"Old sync state requires {previous.name} once to migrate; no other historical ZIPs are needed.")
            old, _, old_sha = read_build(previous, state['build'])
        if old_sha != state['sha256']:
            raise RuntimeError('Stored baseline hash differs from Drive. Stop.')
        state['files'] = {name: digest(data) for name, data in old.items()}
    return state


def local_hash(path):
    try:
        before = path.lstat()
    except FileNotFoundError:
        return None
    if not stat.S_ISREG(before.st_mode) or linked(path):
        raise RuntimeError(f"Expected ordinary file: {path}")
    with path.open('rb') as stream:
        h = hashlib.file_digest(stream, 'sha256').hexdigest()
    after = path.lstat()
    if (before.st_size, before.st_mtime_ns, before.st_ino) != (after.st_size, after.st_mtime_ns, after.st_ino):
        raise RuntimeError(f"File changed while reading: {path}")
    return h


def plan(root, base, target, first):
    rows = []
    # Only paths controlled by numbered builds participate. Other local files are never scanned or removed.
    for name in sorted(base.keys() | target.keys()):
        path = workspace_path(root, name)
        old = base.get(name)
        new = digest(target[name]) if name in target else None
        local = local_hash(path)
        conflict = False
        if local == new:
            action = 'same'
        elif old == new:
            action = 'keep local'
        elif local == old or (first and local is None and name in FIRST_SYNC_RESTORE and new is not None):
            action = 'remove' if new is None else 'add' if local is None else 'replace'
        else:
            conflict = True
            action = 'remove' if new is None else 'add' if local is None else 'replace'
        rows.append({'path': name, 'action': action, 'before': local, 'base': old, 'after': new, 'conflict': conflict})
    return rows


def atomic_write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(dir=path.parent, prefix='.sync-', suffix='.tmp', delete=False) as stream:
            temporary = Path(stream.name)
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def apply(root, rows, target, state_dir, number, sha):
    changes = [r for r in rows if r['action'] in {'add', 'replace', 'remove'}]
    # Preflight all changes before writing. No backup copies are created.
    for row in changes:
        p = workspace_path(root, row['path'])
        if local_hash(p) != row['before']:
            raise RuntimeError(f"Workspace changed after comparison: {p}")
    for row in changes:
        p = workspace_path(root, row['path'])
        if local_hash(p) != row['before']:
            raise RuntimeError(f"Workspace changed during sync: {p}")
        if row['action'] == 'remove':
            p.unlink()
        else:
            atomic_write(p, target[row['path']])
        if local_hash(p) != row['after']:
            raise RuntimeError(f"Write verification failed: {p}")
    # Advance the baseline only after all changes have been verified.
    atomic_write(state_dir / 'baseline.json', json.dumps({'build': number, 'sha256': sha, 'files': {name: digest(data) for name, data in target.items()}}, indent=2).encode())


def main():
    root, folder = find_root(), find_builds()
    state_dir = workspace_path(root, STATE_DIRECTORY)
    state_path = workspace_path(root, STATE_DIRECTORY + '/baseline.json')
    first = not state_path.exists()
    target, manifest, target_sha, number = latest_build(folder)
    state = load_baseline(state_path, folder, target, number, target_sha)
    if number < state['build']:
        raise RuntimeError('Refusing to downgrade the workspace.')
    if number == state['build'] and target_sha != state['sha256']:
        raise RuntimeError('Same build number, different archive hash.')
    if number == state['build'] + 1 and manifest.get('parent_sha256') != state['sha256']:
        raise RuntimeError('Latest build has an unexpected parent hash.')
    rows = plan(root, state['files'], target, first)
    print(f'Workspace: {root}\nDrive: {folder}\nBuild {state["build"]:04d} -> {number:04d}')
    for action in ('add', 'replace', 'remove', 'keep local', 'same'):
        group = [r for r in rows if r['action'] == action]
        print(f'\n{action.upper()}: {len(group)}')
        if action != 'same':
            for row in group:
                suffix = ' [conflict: Drive wins; local changes discarded]' if row['conflict'] else ''
                print('  ' + row['path'] + suffix)
    print(f'Conflicts resolved in favor of Drive: {sum(r["conflict"] for r in rows)}')
    if PREVIEW_ONLY:
        print('Preview only; nothing changed.')
        return
    apply(root, rows, target, state_dir, number, target_sha)
    print(f'Local workspace synchronized through Build {number:04d}. Drive was not modified.')


# Embedded hash-only inventory of verified Build 0000, the user's original workspace.
# This is metadata, not source code or a backup archive. It permits a first sync
# from Build 0000 without downloading Build 0000 or any intermediate build.
INITIAL_BASELINE = (
    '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'
)

if __name__ == '__main__':
    main()
