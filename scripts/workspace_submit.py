"""Submit source changes relative to the installed build, via Google Drive Desktop.
Run deliberately BEFORE syncing. No source files are changed, no network API calls.
"""
import io
import json
import os
from pathlib import Path
import re
import shutil
import tempfile
import zipfile

import workspace_inventory as inventory
import workspace_sync as sync

START_DIRECTORY = None
DRIVE_BUILDS = "C:\\Users\\Admin\\Downloads\\builds"  # Same folder as workspace_sync.py, e.g. G:/My Drive/forbanTearny/builds
# Private or arbitrary binary/data files are not automatically submitted.
# Add exact curated resource paths here if you intend to share their contents.
EXTRA_ASSETS = []
# Explicit deletions only: missing/ignored files do not imply intentional retirement.
DELETE_PATHS = []
# These are often machine-specific. Opt in deliberately if changes are wanted upstream.
INCLUDE_PROJECT_SETTINGS = False
PREVIEW_ONLY = False

MAX_FILE = 32 * 1024 * 1024
MAX_TOTAL = 128 * 1024 * 1024
MAX_ENTRIES = 5000
CODE_ROOTS = {'src', 'apps', 'scratch', 'scripts', 'tests', 'docs'}
CODE_SUFFIXES = {'.py', '.pyi', '.md', '.rst', '.ps1', '.sh', '.bat', '.cmd',
                 '.js', '.jsx', '.ts', '.tsx', '.css', '.html', '.svg', '.sql',
                 '.c', '.cpp', '.h', '.hpp', '.cmake'}
KNOWN_ASSETS = {
    'assets/schemas/dumbmachine_learning.sql', 'assets/schemas/wander.sql',
    'assets/datasets/character_name_pools.json', 'assets/configurations/model_training.yaml',
    'tests/fixtures/sample_conversation.json',
    *('assets/audio/you_dont_need_to_think' + s + '.wav'
      for s in ('', '_pitched', '_altered', '_noise')),
}
FRONTENDS = ('apps/character_lab/frontend/', 'apps/flowtext/frontend/')
BLOCKED_PARTS = {'apex-ignore', '.apex-ignore', '.git', 'models', 'data', 'var',
                 'workspace', 'runtime', 'secrets', '.local-secrets', 'node_modules',
                 'dist', 'build', '.venv', 'venv', 'env', '__pycache__', '.npm-cache',
                 '_cacache', '.cache', 'cache', '.pytest_cache', '.mypy_cache',
                 '.ruff_cache', '.vite', '.next', 'instance', 'generated', 'outputs',
                 'checkpoints', 'logs', 'chatlogs', 'chat_logs', '.apex-web', '.apex-cache'}
SETTINGS = {'pyproject.toml', 'config.toml', '.gitignore', '.python-version'}
# These unmanaged old copies are not source changes to the numbered project.
OLD_UTILITIES = {'scratch/workspace_inventory.py', 'scratch/workspace_sync.py',
                 'scratch/recover_assets.py', 'scratch/workspace_submit.py'}


def allowed(name, extra=(), settings=False):
    p = sync.safe_relative(name)
    parts = [x.casefold() for x in p.parts]
    leaf = parts[-1]
    if (any(x in BLOCKED_PARTS for x in parts)
            or any(x.startswith(('.env', '.apex-', '.sync-')) for x in parts)
            or any(x in {'credentials', 'credential', 'private', 'tokens'} for x in parts)
            or leaf in {'credentials.json', 'token.json', 'auth.json', '.npmrc', '.pypirc',
                        'build_manifest.json', 'changelog.md', 'workspace_report.json', 'submissions.json'}
            or p.suffix.lower() in {'.key', '.secret', '.pem', '.pfx', '.p12', '.db', '.sqlite', '.sqlite3',
                                   '.onnx', '.bin', '.safetensors', '.pt', '.pth', '.gguf', '.zip', '.exe', '.dll', '.log'}
            or name in OLD_UTILITIES):
        return False
    if name in SETTINGS:
        return settings
    if name in KNOWN_ASSETS or (name.startswith('assets/') and name in extra):
        return True
    if name == 'README.md':
        return True
    if p.parts[0] in CODE_ROOTS and p.suffix.lower() in CODE_SUFFIXES:
        return True
    return name.startswith(FRONTENDS) and (leaf in {'package.json', 'package-lock.json',
        'tsconfig.json', 'tsconfig.app.json', 'tsconfig.node.json', 'pnpm-lock.yaml', 'yarn.lock'}
        or p.suffix.lower() in {'.png', '.jpg', '.jpeg', '.webp', '.ico', '.woff', '.woff2'})


def read_bytes(root, name):
    path = sync.workspace_path(root, name)
    before = sync.local_hash(path)
    if before is None:
        raise RuntimeError(f'Missing file: {name}')
    if path.stat().st_size > MAX_FILE:
        raise RuntimeError(f'File exceeds submission limit: {name}')
    data = path.read_bytes()
    if len(data) > MAX_FILE or sync.digest(data) != before or sync.local_hash(path) != before:
        raise RuntimeError(f'File changed during submission: {name}')
    return data


def scan(root):
    # Reuse exact Git ignore semantics from workspace_inventory, without its report write.
    executable = shutil.which('git')
    if not executable:
        raise RuntimeError('Git is required (same as workspace_inventory.py).')
    if not (root / '.gitignore').is_file() or sync.linked(root / '.gitignore'):
        raise RuntimeError('A regular root .gitignore is required before submitting.')
    env = {k: v for k, v in os.environ.items() if not k.startswith('GIT_')}
    with tempfile.TemporaryDirectory(prefix='workspace-submit-') as directory:
        temporary = Path(directory)
        empty = temporary / 'empty'
        empty.touch()
        env.update(GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL=str(empty))
        metadata = temporary / 'git'
        inventory.git_run([executable, 'init', '--bare', '--quiet', '--template=', str(metadata)], root, env)
        git = [executable, f'--git-dir={metadata}', f'--work-tree={root}', '-c', f'core.excludesFile={empty}']
        pending = [root]
        while pending:
            entries = []
            for parent in pending:
                for path in sorted(parent.iterdir()):
                    name = path.relative_to(root).as_posix()
                    if path.name.casefold() in BLOCKED_PARTS or path.name.casefold().startswith('.apex-'):
                        continue
                    if sync.linked(path):
                        print(f'Skipped linked path: {name}')
                        continue
                    is_dir = path.is_dir()
                    if is_dir and name.split('/')[0] not in CODE_ROOTS | {'assets'}:
                        continue
                    if is_dir or allowed(name, EXTRA_ASSETS, INCLUDE_PROJECT_SETTINGS):
                        entries.append((name, is_dir, False))
            ignored = inventory.ignored_paths(git, root, env, entries) if entries else set()
            pending = []
            for name, is_dir, _ in entries:
                if name in ignored:
                    continue
                if is_dir:
                    pending.append(root / name)
                else:
                    yield name


def collect(root, state):
    base = state['files']
    changes, contents = [], {}
    for name in sorted(set(scan(root))):
        path = sync.workspace_path(root, name)
        if sync.local_hash(path) == base.get(name):
            continue
        data = read_bytes(root, name)
        new = sync.digest(data)
        if new == base.get(name):
            continue
        contents[name] = data
        changes.append({'path': name, 'before': base.get(name), 'after': new})
        if sum(map(len, contents.values())) > MAX_TOTAL or len(changes) > MAX_ENTRIES:
            raise RuntimeError('Submission exceeds size/count limit.')
    for name in sorted(set(DELETE_PATHS)):
        if not allowed(name, EXTRA_ASSETS, INCLUDE_PROJECT_SETTINGS) or name not in base:
            raise RuntimeError(f'Not an eligible managed deletion: {name}')
        if sync.local_hash(sync.workspace_path(root, name)) is not None:
            raise RuntimeError(f'Deletion path still exists: {name}')
        changes.append({'path': name, 'before': base[name], 'after': None})
    if len(changes) > MAX_ENTRIES:
        raise RuntimeError('Too many submission changes.')
    manifest = {'schema': 1, 'base_build': state['build'], 'base_sha256': state['sha256'],
                'changes': sorted(changes, key=lambda x: x['path'])}
    return manifest, contents


def packet_bytes(manifest, contents):
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED) as z:
        # Stable ZIP metadata makes duplicate submissions byte-identical.
        for name, data in [('submission.json', json.dumps(manifest, sort_keys=True, indent=2).encode()),
                           *[('files/' + p, b) for p, b in sorted(contents.items())]]:
            entry = zipfile.ZipInfo(name)
            entry.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(entry, data)
    return output.getvalue()


def main():
    sync.START_DIRECTORY = START_DIRECTORY
    sync.DRIVE_BUILDS = DRIVE_BUILDS
    root = sync.find_root()
    folder = sync.find_builds()
    state_path = sync.workspace_path(root, sync.STATE_DIRECTORY + '/baseline.json')
    if not state_path.is_file():
        raise RuntimeError('No installed baseline. Run workspace_sync.py first.')
    state = json.loads(state_path.read_text(encoding='utf-8'))
    if 'files' not in state:
        raise RuntimeError('Old baseline format. Update workspace_sync.py and migrate its state first.')
    manifest, contents = collect(root, state)
    print(f'Installed build: {state["build"]:04d}')
    for change in manifest['changes']:
        kind = 'DELETE' if change['after'] is None else 'ADD' if change['before'] is None else 'EDIT'
        print(kind, change['path'])
    if not manifest['changes']:
        print('No eligible changes.'); return
    # Missing files are intentionally not treated as implicit deletions.
    if PREVIEW_ONLY:
        print('Preview only; no submission created.'); return
    data = packet_bytes(manifest, contents)
    sha = sync.digest(data)
    inbox = folder.parent / 'submissions'
    if sync.linked(inbox) or inbox.resolve().is_relative_to(root.resolve()):
        raise RuntimeError('Unsafe submissions directory.')
    inbox.mkdir(exist_ok=True)
    target = inbox / f'submission-{state["build"]:04d}-{sha}.zip'
    if sync.linked(target):
        raise RuntimeError('Linked submission destination.')
    if target.exists():
        if target.read_bytes() != data:
            raise RuntimeError('Existing submission hash conflict.')
    else:
        sync.atomic_write(target, data)
    print(f'Submission: {target}\nSHA-256: {sha}')
    print('Local source unchanged. Drive Desktop must finish uploading before syncing.')
    print('Do not sync conflicting changes away until the development job acknowledges this packet.')


if __name__ == '__main__':
    main()
