"""Explicit, standard-library-only project configuration and path resolution."""
from pathlib import Path
import os
import tomllib


def _is_project(path):
    if (path / 'config.toml').is_file():
        return True
    try:
        with (path / 'pyproject.toml').open('rb') as file:
            return tomllib.load(file).get('project', {}).get('name', '').lower() == 'forbantearny'
    except (FileNotFoundError, tomllib.TOMLDecodeError):
        return False


def project_root(root=None):
    """Explicit root > environment > nearest project marker > source checkout > cwd."""
    if root is None:
        root = os.environ.get('FORBANTEARNY_ROOT')
    if root is not None:
        return Path(root).expanduser().resolve()
    cwd = Path.cwd().resolve()
    for path in (cwd, *cwd.parents):
        if _is_project(path):
            return path
    source = Path(__file__).resolve().parents[2]
    if _is_project(source):
        return source
    return cwd


def load_config(root=None):
    """Return a plain dictionary. Missing config is valid; malformed TOML raises."""
    root = project_root(root)
    path = root / 'config.toml'
    try:
        with path.open('rb') as file:
            return tomllib.load(file)
    except FileNotFoundError:
        return {}


def resource_path(name, *, root=None, override=None):
    """Return a resource path without creating it. Relative paths are root-relative."""
    defaults = {'assets': 'assets', 'models': 'apex-ignore/models', 'data': 'apex-ignore/data',
                'runtime': 'apex-ignore/runtime', 'ipc': 'apex-ignore/runtime/ipc',
                'workspace': 'apex-ignore/data/workspace', 'cache': 'apex-ignore/cache',
                'secrets': 'apex-ignore/secrets'}
    if name not in defaults:
        raise ValueError(f'Unknown resource: {name}')
    root = project_root(root)
    value = override if override is not None else os.environ.get(f'FORBANTEARNY_{name.upper()}')
    if value is None:
        value = load_config(root).get('paths', {}).get(name, defaults[name])
    if not isinstance(value, (str, os.PathLike)) or not str(value).strip():
        raise ValueError(f'Invalid path for {name}: expected nonempty path')
    return (root / Path(value).expanduser()).resolve()


def read_api_key(*, root=None, explicit=None):
    """Explicit key > environment > shared Playground key > configured legacy file."""
    if explicit is not None:
        return explicit.strip() or None
    value = os.environ.get('OPENROUTER_API_KEY')
    if value and value.strip():
        return value.strip()
    root = project_root(root)
    shared = root / '.local-secrets' / 'openrouter.key'
    try:
        if shared.is_symlink() or shared.stat().st_size > 8192:
            raise OSError('Invalid local OpenRouter credential file')
        value = shared.read_text(encoding='utf-8').strip()
        if value:
            return value
    except FileNotFoundError:
        pass
    filename = load_config(root).get('llm', {}).get('key_file', 'openrouter.key')
    try:
        return (root / Path(filename).expanduser()).read_text(encoding='utf-8').strip() or None
    except FileNotFoundError:
        return None
