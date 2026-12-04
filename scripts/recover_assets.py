"""Recover original forbanTearny assets from sibling repositories.
Type-based layout migration. No dependencies, downloads, prompts or backups.
Copies known originals and relocates previously recovered local files. Never modifies original repositories.
"""
from pathlib import Path
import hashlib
import json
import os
import tempfile
import tomllib

# Edit only if the default locations are wrong.
START_DIRECTORY = None
SOURCE_DIRECTORY = None  # defaults to forbanTearny's parent (code)
MAX_FILE_BYTES = 128 * 1024 * 1024
MIGRATE_EXISTING = True

# (original repository, possible exact relative paths, destination relative to project root)
FILES = [
    ('dumbmachinev2', ['src/dumbmachine_learning/db/schema.sql'], 'assets/schemas/dumbmachine_learning.sql'),
    ('forgeAlka', ['tests/fixtures/sample_conversation.json'], 'tests/fixtures/sample_conversation.json'),
    ('nerbyVicks', ['wander/schema.sql', 'src/wander/schema.sql'], 'assets/schemas/wander.sql'),
    ('flerbyFlerb', ['backend/character_lab/character_name_pools.json', 'src/character_lab/character_name_pools.json'], 'assets/datasets/character_name_pools.json'),
    ('florian-diblet', ['config.yaml', 'src/config.yaml'], 'assets/configurations/model_training.yaml'),
    ('lodon-qibs', ['data/dags/cw7v2.json'], 'assets/datasets/dags/cw7v2.json'),
]
for name in ('you_dont_need_to_think.wav', 'you_dont_need_to_think_pitched.wav',
             'you_dont_need_to_think_altered.wav', 'you_dont_need_to_think_noise.wav'):
    FILES.append(('forgeAlka', [name, 'apps/scratch/' + name], 'assets/audio/' + name))

# Copy complete relevant source trees, preserving relative references.
TREES = [
    ('nerbyVicks', ['wander/templates', 'src/wander/templates'], 'apps/wander/templates'),
    ('nerbyVicks', ['wander/static', 'src/wander/static'], 'apps/wander/static'),
    ('flerbyFlerb', ['frontend'], 'apps/character_lab/frontend'),
    ('lodon-qibs', ['frontend'], 'apps/flowtext/frontend'),
]
# Old local paths from Build 0018/0019, not original repositories.
LOCAL_FILES = {
    'assets/dumbmachine_learning/schema.sql': 'assets/schemas/dumbmachine_learning.sql',
    'assets/wander/schema.sql': 'assets/schemas/wander.sql',
    'assets/character_lab/character_name_pools.json': 'assets/datasets/character_name_pools.json',
    'assets/model_training/config.yaml': 'assets/configurations/model_training.yaml',
    'assets/flowtext/dags/cw7v2.json': 'assets/datasets/dags/cw7v2.json',
    'assets/apexdev/fixtures/sample_conversation.json': 'tests/fixtures/sample_conversation.json',
}
for name in ('you_dont_need_to_think.wav', 'you_dont_need_to_think_pitched.wav',
             'you_dont_need_to_think_altered.wav', 'you_dont_need_to_think_noise.wav'):
    LOCAL_FILES['assets/violint/' + name] = 'assets/audio/' + name
LOCAL_TREES = {
    'assets/character_lab/frontend': 'apps/character_lab/frontend',
    'assets/flowtext/frontend': 'apps/flowtext/frontend',
    'assets/wander/templates': 'apps/wander/templates',
    'assets/wander/static': 'apps/wander/static',
}

# No generic copy of arbitrary JSON/YAML, secrets, models or private datasets.
SKIP_DIRS = {'.git', '.vs', '.venv', 'venv', 'env', 'node_modules', '__pycache__',
             '.pytest_cache', '.apex-ignore', 'apex-ignore', 'models', 'secrets',
             '.local-secrets', '.cache', '.npm-cache', '_cacache', 'site-packages', 'coverage', '.next', '.vite', 'dist-cache', 'build', 'out', 'logs'}
WEB_EXTENSIONS = {'.html', '.htm', '.css', '.scss', '.sass', '.less', '.js', '.mjs',
                  '.cjs', '.jsx', '.ts', '.tsx', '.vue', '.svelte', '.json', '.svg',
                  '.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.woff', '.woff2',
                  '.ttf', '.otf', '.map', '.txt', '.md', '.xml', '.yaml', '.yml', '.wasm'}

def project_root():
    start = Path(START_DIRECTORY or __file__).resolve()
    if start.is_file():
        start = start.parent
    for path in (start, *start.parents):
        if (path / 'pyproject.toml').is_file():
            return path
    raise RuntimeError('No pyproject.toml found above ' + str(start))


def linked(path):
    return path.is_symlink() or getattr(path, 'is_junction', lambda: False)()


def safe_path(root, path):
    """Reject link/junction traversal even for existing destination files."""
    relative = path.relative_to(root)
    cursor = root
    for component in relative.parts:
        cursor = cursor / component
        if linked(cursor):
            raise RuntimeError(f'Refusing linked path: {cursor}')
    return path


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def walk(root, excluded=None):
    for base, directories, names in os.walk(root, followlinks=False):
        base = Path(base)
        directories[:] = sorted(d for d in directories
                                if d.lower() not in SKIP_DIRS
                                and d.lower() not in {'.github', '.idea', '.vscode', '.next', '.vite', '.turbo', '.parcel-cache', '.ruff_cache', '.mypy_cache'}
                                and not linked(base / d)
                                and (excluded is None or base / d != excluded))
        for name in sorted(names):
            p = base / name
            if not linked(p) and p.is_file():
                yield p


def tree_file_allowed(path):
    """Keep source/config/lock files, not known credential or local-state files."""
    name = path.name.casefold()
    if name.startswith('.env') and name != '.env.example':
        return False
    if name in {'.npmrc', '.pypirc', 'credentials.json', 'secrets.json',
                'service-account.json', 'id_rsa', 'id_ed25519', 'desktop.ini', 'thumbs.db'}:
        return False
    return path.suffix.casefold() not in {'.key', '.pem', '.pfx', '.p12', '.secret',
                '.db', '.sqlite', '.sqlite3', '.log', '.part', '.onnx', '.bin', '.gguf'}


def migrate_existing(root, report):
    """Relocate only known files; remove old copy only after byte verification."""
    pairs = list(LOCAL_FILES.items())
    for old, new in LOCAL_TREES.items():
        folder = safe_path(root, root / old)
        if folder.is_dir():
            for p in walk(folder):
                if tree_file_allowed(p):
                    rel = p.relative_to(folder).as_posix()
                    pairs.append((old + '/' + rel, new + '/' + rel))
                else:
                    report.append({'source': p.relative_to(root).as_posix(), 'status': 'excluded_local_file'})
    for old, new in pairs:
        src = safe_path(root, root / old)
        dest = safe_path(root, root / new)
        if not src.is_file():
            continue
        entry = {'source': old, 'destination': new, 'sha256': digest(src)}
        if dest.exists() and (not dest.is_file() or digest(dest) != entry['sha256']):
            entry['status'] = 'destination_conflict'
        elif src.stat().st_size > MAX_FILE_BYTES:
            entry['status'] = 'size_limit'
        else:
            if not dest.exists():
                data = src.read_bytes()
                if hashlib.sha256(data).hexdigest() != entry['sha256']:
                    raise RuntimeError(f'Source changed while reading: {src}')
                write_atomic(dest, data)
            if digest(dest) != entry['sha256'] or digest(src) != entry['sha256']:
                raise RuntimeError(f'File changed during migration: {src}')
            src.unlink()
            entry['status'] = 'relocated'
            # Only remove empty old directories. Never remove unrelated contents.
            parent = src.parent
            while parent != root / 'assets' and parent != root:
                try:
                    parent.rmdir()
                except OSError:
                    break
                parent = parent.parent
        report.append(entry)
        print(entry['status'], old, '->', new)


def find_repos(source, project, wanted):
    found = {name: [] for name in wanted}
    # Search up to three directory levels for original repositories. Stop at a match.
    for base, dirs, _ in os.walk(source, followlinks=False):
        base = Path(base)
        if base != source:
            matches = [name for name in wanted if base.name.casefold() == name.casefold()]
            if matches:
                for name in matches:
                    found[name].append(base)
                dirs[:] = []
                continue
        dirs[:] = [d for d in dirs if len(base.relative_to(source).parts) < 3
                   and d.lower() not in SKIP_DIRS and not d.startswith('.')
                   and base / d != project and not linked(base / d)]
    return found


def write_atomic(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        tmp = Path(stream.name)
        stream.write(data)
    try:
        os.replace(tmp, path)
    finally:
        tmp.unlink(missing_ok=True)


def choose_file(candidates):
    # Multiple byte-identical copies are fine; conflicting versions are not guessed.
    candidates = sorted(set(candidates))
    if not candidates:
        return None, 'missing'
    if any(p.stat().st_size > MAX_FILE_BYTES for p in candidates):
        return None, 'size_limit'
    if len({digest(p) for p in candidates}) != 1:
        return None, 'ambiguous'
    return candidates[0], None


def main():
    root = project_root()
    source = Path(SOURCE_DIRECTORY).resolve() if SOURCE_DIRECTORY else root.parent
    if not source.is_dir() or source == root or root in source.parents:
        raise RuntimeError('SOURCE_DIRECTORY must be outside the destination project')
    config_path = safe_path(root, root / 'config.toml')
    config = tomllib.loads(config_path.read_text(encoding='utf-8'))
    assets = root / 'assets'
    # All recovered files use one canonical root. Refuse conflicting custom settings.
    configured = os.environ.get('FORBANTEARNY_ASSETS', config.get('paths', {}).get('assets', 'assets'))
    if (root / configured).resolve() != assets.resolve():
        raise RuntimeError('Set the assets resource path to assets before recovery')
    safe_path(root, assets)
    repos = find_repos(source, root, {r for r, _, _ in FILES + TREES})
    report = {'project': str(root), 'source_directory': str(source), 'reference_build': 21,
              'repositories': {k: [str(p) for p in v] for k, v in repos.items()},
              'assets': [], 'relocations': [], 'additional_candidates': []}
    if MIGRATE_EXISTING:
        migrate_existing(root, report['relocations'])
    indices = {}
    used = set()

    def copy_asset(repo, src, dest):
        used.add(src)
        target = safe_path(root, root / dest)
        entry = {'repository': repo, 'source': str(src), 'destination': dest}
        if src.stat().st_size > MAX_FILE_BYTES:
            entry['status'] = 'size_limit'
        else:
            h = digest(src)
            entry.update(sha256=h, size_bytes=src.stat().st_size)
            if target.exists():
                entry['status'] = 'unchanged' if target.is_file() and digest(target) == h else 'destination_conflict'
            else:
                data = src.read_bytes()
                if hashlib.sha256(data).hexdigest() != h:
                    raise RuntimeError(f'Source changed while reading: {src}')
                write_atomic(target, data)
                entry['status'] = 'copied'
        report['assets'].append(entry)
        print(entry['status'], entry['destination'])

    for repo, paths, dest in FILES:
        candidates = [p / rel for p in repos[repo] for rel in paths
                      if (p / rel).is_file() and not linked(p / rel)]
        candidates = [p for p in candidates if any(p.is_relative_to(r) and safe_path(r, p) for r in repos[repo])]
        if not candidates:
            if repo not in indices:
                indices[repo] = [p for r in repos[repo] for p in walk(r)]
            candidates = [p for p in indices[repo] if p.name.casefold() in {Path(rel).name.casefold() for rel in paths}]
        src, reason = choose_file(candidates)
        if reason:
            report['assets'].append({'repository': repo, 'destination': dest,
                                     'status': reason, 'candidates': [str(p) for p in candidates],
                                     'expected': paths})
            print(reason, dest)
        else:
            copy_asset(repo, src, dest)

    for repo, paths, dest in TREES:
        candidates = [p / rel for p in repos[repo] for rel in paths if (p / rel).is_dir() and not linked(p / rel)]
        if len(candidates) != 1:
            report['assets'].append({'repository': repo, 'destination': dest,
                                     'status': 'missing' if not candidates else 'ambiguous',
                                     'candidates': [str(p) for p in candidates], 'expected': paths})
            continue
        folder = candidates[0]
        safe_path(source, folder)
        for p in walk(folder):
            if not tree_file_allowed(p):
                continue
            copy_asset(repo, p, dest + '/' + p.relative_to(folder).as_posix())
        if dest.endswith('/frontend') and not (root / dest / 'dist/index.html').is_file():
            report['assets'].append({'repository': repo, 'destination': dest + '/dist/index.html',
                                     'status': 'frontend_not_built'})

    # Report additional plausible source assets, without copying unreviewed private data.
    migration = json.loads((root / 'migration-map.json').read_text(encoding='utf-8'))
    all_repos = {p.split('/')[1] for p in migration if len(p.split('/')) > 2}
    for repo, locations in find_repos(source, root, all_repos).items():
        for location in locations:
            for p in walk(location):
                if p not in used and not p.name.startswith('.') and p.suffix.lower() in WEB_EXTENSIONS | {'.sql', '.wav', '.mp3', '.csv', '.jsonl', '.sf2', '.mid', '.flac', '.toml', '.pdf', '.docx'}:
                    report['additional_candidates'].append({'repository': repo, 'path': p.relative_to(location).as_posix(), 'size_bytes': p.stat().st_size})
    # The report contains paths and hashes, not asset contents or credentials.
    report_path = safe_path(root, root / 'apex-ignore/asset_recovery_report.json')
    write_atomic(report_path, json.dumps(report, indent=2, ensure_ascii=False).encode('utf-8'))
    from collections import Counter
    print('Assets:', dict(Counter(x['status'] for x in report['assets'])))
    print('Relocations:', dict(Counter(x['status'] for x in report['relocations'])))
    print('Report:', report_path)


if __name__ == '__main__':
    main()
