"""Strict YAML banks with shallow, per-bell defaults."""
from pathlib import Path
import yaml
from .models import Bell, Mode


class UniqueKeyLoader(yaml.SafeLoader):
    """Reject accidental repeated keys rather than silently losing edits."""


def _mapping(loader, node):
    result = {}
    for key_node, value_node in node.value:
        key = loader.construct_object(key_node)
        try:
            if key in result:
                raise ValueError(f'duplicate YAML key {key!r}')
            result[key] = loader.construct_object(value_node)
        except TypeError as exc:
            raise ValueError('YAML mapping keys must be scalar values') from exc
    return result


UniqueKeyLoader.add_constructor(yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, _mapping)


def read_yaml(path):
    try:
        data = yaml.load(Path(path).read_text(encoding='utf-8'), Loader=UniqueKeyLoader)
        if not isinstance(data, dict):
            raise ValueError('expected a YAML mapping')
        return data
    except (OSError, yaml.YAMLError, ValueError) as exc:
        raise ValueError(f'{path}: {exc}') from exc


def parse_bank(data):
    if set(data) - {'defaults', 'bells'}:
        raise ValueError('bank: unknown keys')
    defaults = data.get('defaults', {})
    if not isinstance(defaults, dict) or 'name' in defaults:
        raise ValueError('defaults: expected parameter mapping without name')
    if not isinstance(data.get('bells'), list) or not data['bells']:
        raise ValueError('bells: expected a nonempty list')
    result, names = [], set()
    for index, entry in enumerate(data['bells'], 1):
        label = entry.get('name', index) if isinstance(entry, dict) else index
        try:
            if not isinstance(entry, dict):
                raise ValueError('expected a mapping')
            values = defaults | entry
            if 'name' not in values:
                raise ValueError('name is required')
            if 'modes' not in values and 'pitch' not in values:
                raise ValueError('pitch is required for automatic modes')
            if 'modes' in values:
                if not isinstance(values['modes'], list):
                    raise ValueError('modes: expected a list')
                values['modes'] = tuple(Mode(**m) for m in values['modes'])
            bell = Bell(**values)
            if bell.name.casefold() in names:
                raise ValueError('duplicate name (case-insensitive for Windows)')
            names.add(bell.name.casefold())
            result.append(bell)
        except (TypeError, ValueError) as exc:
            raise ValueError(f'bell {label}: {exc}') from exc
    return result


def load_bank(path):
    try:
        return parse_bank(read_yaml(path))
    except ValueError as exc:
        raise ValueError(f'{path}: {exc}') from exc


def save_bank(data, path):
    parse_bank(data)
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(yaml.safe_dump(data, sort_keys=False, allow_unicode=True), encoding='utf-8')
