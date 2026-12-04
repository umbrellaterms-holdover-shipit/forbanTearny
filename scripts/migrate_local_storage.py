"""One-time, repeatable local storage migration. Standard library only.
Close applications and stop IPC, model downloads and sync before running.
No prompts, backups, network calls or overwrites of different files.
"""
from pathlib import Path
import hashlib
import os
import stat
import tomllib

START_DIRECTORY = None

# Preserve relative names, including SQLite sidecars and offline model files.
# Sync state and root credentials remain in their old locations this build.
MOVES = {
    'models': 'apex-ignore/models',
    'data': 'apex-ignore/data',
    'var': 'apex-ignore/runtime',
    'workspace': 'apex-ignore/data/workspace',
    'src/data/reports': 'apex-ignore/data/pastoral_sim/reports',
}
PATHS = {'models': MOVES['models'], 'data': MOVES['data'],
         'runtime': MOVES['var'], 'ipc': 'apex-ignore/runtime/ipc',
         'workspace': MOVES['workspace'], 'cache': 'apex-ignore/cache',
         'secrets': 'apex-ignore/secrets'}
IGNORE = ('/apex-ignore/', '/.apex-ignore/', '.npm-cache/', '_cacache/')


def find_root():
    start = Path(START_DIRECTORY or __file__).resolve()
    if start.is_file():
        start = start.parent
    for p in (start, *start.parents):
        if (p / 'pyproject.toml').is_file():
            with (p / 'pyproject.toml').open('rb') as f:
                if tomllib.load(f).get('project', {}).get('name', '').casefold() == 'forbantearny':
                    return p
    raise RuntimeError('Cannot find forbanTearny pyproject.toml')


def checked(root, path):
    """Refuse links, junctions and other Windows reparse points."""
    cursor = root
    for part in path.relative_to(root).parts:
        cursor /= part
        try:
            info = cursor.lstat()
        except FileNotFoundError:
            continue
        if stat.S_ISLNK(info.st_mode) or getattr(info, 'st_file_attributes', 0) & 0x400:
            raise RuntimeError(f'Linked path, not migrated: {cursor}')
    return path


def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def validate_configuration(root):
    with checked(root, root / 'config.toml').open('rb') as f:
        paths = tomllib.load(f).get('paths', {})
    for name, expected in PATHS.items():
        value = os.environ.get('FORBANTEARNY_' + name.upper(), paths.get(name, expected))
        if (root / Path(value).expanduser()).resolve() != (root / expected).resolve():
            raise RuntimeError(f'Custom {name} location; migration refused. Review config and migrate manually.')
    # These consumers have their own overrides; don't silently move their files.
    for env in ('FLOWTEXT_PROJECT_ROOT', 'FLOWTEXT_DATA_DIR', 'FLOWTEXT_WORKSPACE', 'DATA_DIR', 'FORBANTEARNY_ROOT'):
        if os.environ.get(env):
            raise RuntimeError(f'Custom {env} is set; migration refused. Review it first.')


def plan(root):
    """Preflight every file and destination before moving anything."""
    entries = []
    directories = set()
    destination_dirs = set()
    targets = {}
    for old, new in MOVES.items():
        source = checked(root, root / old)
        dest = checked(root, root / new)
        if not source.exists():
            continue
        if not source.is_dir() or (dest.exists() and not dest.is_dir()):
            raise RuntimeError(f'Expected directory: {source} or {dest}')
        for base, dirs, files in os.walk(source, followlinks=False):
            base = Path(base)
            directories.add(base)
            target_dir = checked(root, dest / base.relative_to(source))
            destination_dirs.add(target_dir)
            if target_dir.exists() and not target_dir.is_dir():
                raise RuntimeError(f'Directory conflict: {target_dir}')
            for d in dirs:
                checked(root, base / d)
            for name in sorted(files):
                src = checked(root, base / name)
                dst = checked(root, target_dir / name)
                if not src.is_file():
                    raise RuntimeError(f'Not a regular file: {src}')
                key = dst.relative_to(root).as_posix().casefold()
                if key in targets:
                    raise RuntimeError(f'Two sources target {dst}: {targets[key]} and {src}')
                targets[key] = src
                if dst.exists() and (not dst.is_file() or digest(src) != digest(dst)):
                    raise RuntimeError(f'Different destination exists: {dst}; source kept: {src}')
                entries.append((src, dst))
    # A file at a target directory is also a conflict, including future paths.
    for key in targets:
        if any(parent.as_posix() in targets for parent in Path(key).parents):
            raise RuntimeError(f'File/directory conflict: {key}')
    for d in destination_dirs:
        if d.relative_to(root).as_posix().casefold() in targets:
            raise RuntimeError(f'File/directory conflict: {d}')
    return entries, directories, destination_dirs


def migrate(root):
    validate_configuration(root)
    entries, directories, destination_dirs = plan(root)
    # Only same-volume relocation. No overwrite race: Windows rename fails if
    # destination exists; POSIX link is exclusive and preserves inode/metadata.
    for src, dst in entries:
        checked(root, src)
        checked(root, dst)
        dst.parent.mkdir(parents=True, exist_ok=True)
        if dst.exists():
            if not dst.is_file() or digest(src) != digest(dst):
                raise RuntimeError(f'Destination changed: {dst}')
            src.unlink()
        elif os.name == 'nt':
            os.rename(src, dst)
        else:
            os.link(src, dst)
            src.unlink()
        print(f'{src.relative_to(root)} -> {dst.relative_to(root)}')
    for p in sorted(destination_dirs, key=lambda p: len(p.parts)):
        checked(root, p).mkdir(parents=True, exist_ok=True)
    for p in sorted(directories, key=lambda p: len(p.parts), reverse=True):
        try:
            p.rmdir()
        except OSError:
            pass
    for name in ('data', 'runtime', 'ipc', 'workspace', 'cache', 'secrets', 'models'):
        checked(root, root / PATHS[name]).mkdir(parents=True, exist_ok=True)
    # Add rules to existing user gitignore, not a managed replacement.
    ignore = checked(root, root / '.gitignore')
    old = ignore.read_bytes() if ignore.exists() else b''
    missing = [line.encode() for line in IGNORE if line.encode() not in old.splitlines()]
    if missing:
        with ignore.open('ab') as f:
            f.write((b'\n' if old and not old.endswith(b'\n') else b'') + b'\n'.join(missing) + b'\n')
    return len(entries)


if __name__ == '__main__':
    print(f'Migrated {migrate(find_root())} files. Existing sync state and root credentials left unchanged.')
