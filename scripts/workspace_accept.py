"""Validate a submitted delta against actual verified build bytes, then stage it.
Development-side utility. Does not execute submitted code, publish, or edit original ZIPs.
"""
import io
import json
from pathlib import Path
import re
import stat
import zipfile

import workspace_submit as submit
import workspace_sync as sync

BASE_ARCHIVE = None
HEAD_ARCHIVE = None
SUBMISSION = None
STAGING_DIRECTORY = None  # Must not exist. Set explicitly for a new disposable staging tree.


def archive(path):
    match = re.fullmatch(r'build-(\d{4,})\.zip', path.name)
    if not match:
        raise RuntimeError('Expected numbered build archive.')
    return sync.read_build(path, int(match[1]))


def read_packet(path):
    if path.stat().st_size > submit.MAX_TOTAL + 8*1024*1024:
        raise RuntimeError('Oversized submission archive.')
    raw = path.read_bytes()
    sha = sync.digest(raw)
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        entries = z.infolist()
        if (len(entries) > submit.MAX_ENTRIES + 1 or sum(e.file_size for e in entries) > submit.MAX_TOTAL + 4*1024*1024
                or any(e.is_dir() or stat.S_ISLNK(e.external_attr >> 16) for e in entries)
                or len({e.filename.casefold() for e in entries}) != len(entries)):
            raise RuntimeError('Unsafe, duplicate or oversized submission entries.')
        if z.testzip() is not None:
            raise RuntimeError('Submission CRC failure.')
        m = json.loads(z.read('submission.json'))
        if m.get('schema') != 1 or type(m.get('base_build')) is not int:
            raise RuntimeError('Unsupported submission manifest.')
        if path.name != f'submission-{m["base_build"]:04d}-{sha}.zip':
            raise RuntimeError('Submission filename/hash mismatch.')
        expected = {'submission.json'}
        contents = {}
        seen = set()
        for c in m['changes']:
            name = c['path']
            # Explicitly submitted extra curated assets/settings still require human/agent inspection.
            if not submit.allowed(name, extra={name}, settings=True) or name.casefold() in seen:
                raise RuntimeError(f'Forbidden or duplicate submission path: {name}')
            seen.add(name.casefold())
            for value in (c['before'], c['after']):
                if value is not None and not re.fullmatch(r'[0-9a-f]{64}', value):
                    raise RuntimeError('Invalid file digest.')
            if c['before'] == c['after']:
                raise RuntimeError('Redundant submission change.')
            if c['after'] is not None:
                member = 'files/' + name
                expected.add(member)
                if z.getinfo(member).file_size > submit.MAX_FILE:
                    raise RuntimeError('Oversized submitted file.')
                data = z.read(member)
                if sync.digest(data) != c['after']:
                    raise RuntimeError(f'Content hash mismatch: {name}')
                contents[name] = data
        if set(z.namelist()) != expected or len(m['changes']) > submit.MAX_ENTRIES:
            raise RuntimeError('Unexpected submission payload.')
    return m, contents, sha


def merge(base, head, changes, contents):
    result = dict(head)
    conflicts = []
    for c in changes:
        p = c['path']
        before = sync.digest(base[p]) if p in base else None
        current = sync.digest(head[p]) if p in head else None
        if c['before'] != before:
            raise RuntimeError(f'Incorrect base hash: {p}')
        if current == c['after']:
            continue  # Already incorporated.
        if current != before:
            conflicts.append(p)
            continue
        if c['after'] is None:
            result.pop(p, None)
        else:
            result[p] = contents[p]
    if conflicts:
        raise RuntimeError('Submission conflicts (nothing staged): ' + ', '.join(conflicts))
    # Reject Windows case aliases and file/directory collisions across all resulting paths.
    seen = {}
    for name in result:
        p = sync.safe_relative(name)
        for part in (p, *p.parents):
            if part.as_posix() == '.': continue
            old = seen.setdefault(part.as_posix().casefold(), part.as_posix())
            if old != part.as_posix():
                raise RuntimeError(f'Case collision: {old} / {part}')
        if any(parent.as_posix() in result for parent in p.parents):
            raise RuntimeError(f'File/directory collision: {name}')
    return result


def stage(base_archive, head_archive, packet, destination):
    base, bm, base_sha = archive(Path(base_archive))
    head, hm, _ = archive(Path(head_archive))
    m, contents, sha = read_packet(Path(packet))
    if m['base_build'] != bm['build'] or m['base_sha256'] != base_sha or bm['build'] > hm['build']:
        raise RuntimeError('Submission base does not match verified archive.')
    merged = merge(base, head, m['changes'], contents)
    target = Path(destination)
    target.mkdir(parents=False, exist_ok=False)
    for name, data in merged.items():
        sync.atomic_write(sync.workspace_path(target, name), data)
    print(f'Staged submission {sha} in {target}; inspect and test before publishing.')
    return sha, m['changes']


def main():
    if any(x is None for x in (BASE_ARCHIVE, HEAD_ARCHIVE, SUBMISSION, STAGING_DIRECTORY)):
        raise RuntimeError('Set all four paths at the top of this script.')
    stage(BASE_ARCHIVE, HEAD_ARCHIVE, SUBMISSION, STAGING_DIRECTORY)


if __name__ == '__main__':
    main()
