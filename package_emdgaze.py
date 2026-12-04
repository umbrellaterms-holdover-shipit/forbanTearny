"""Package an existing PyInstaller one-folder build; no rebuild or downloads."""
from pathlib import Path
import os
import zipfile

ROOT = Path(__file__).resolve().parent
DIST = ROOT / 'dist' / 'emdgaze'
RELEASE = ROOT / 'dist' / 'emdgaze-windows-x64.zip'
# Only enable after reviewing the YAML for personal data.
INCLUDE_CONFIG = False


def package(dist=DIST, release=RELEASE):
    dist, release = Path(dist), Path(release)
    required = ['emdgaze.exe', 'apex-ignore/runtime/face_landmarker.task']
    for name in required:
        p = dist / name
        if not p.is_file() or not p.stat().st_size:
            raise SystemExit(f'Missing or empty required file: {p}')
    internal = dist / '_internal'
    if not internal.is_dir() or not (internal / 'python312.dll').is_file():
        raise SystemExit('Missing _internal/python312.dll; build with Windows Python 3.12 first.')
    files = [dist / name for name in required]
    files += sorted(p for p in internal.rglob('*') if p.is_file())
    for name in ('LICENSES', 'THIRD_PARTY_NOTICES.txt', 'README.txt'):
        p = dist / name
        if p.is_file():
            files.append(p)
        elif p.is_dir():
            files.extend(sorted(f for f in p.rglob('*') if f.is_file()))
    if INCLUDE_CONFIG:
        p = dist / 'var/EMDRemember.yaml'
        if p.is_file():
            files.append(p)
    for p in files:
        if not p.resolve().is_relative_to(dist.resolve()) or p.is_symlink():
            raise SystemExit(f'Unexpected linked file: {p}')
    release.parent.mkdir(parents=True, exist_ok=True)
    temp = release.with_suffix('.zip.tmp')
    try:
        with zipfile.ZipFile(temp, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            for p in files:
                z.write(p, (Path('emdgaze') / p.relative_to(dist)).as_posix())
        with zipfile.ZipFile(temp) as z:
            bad = z.testzip()
            if bad:
                raise RuntimeError(f'ZIP integrity check failed: {bad}')
        os.replace(temp, release)
    finally:
        temp.unlink(missing_ok=True)
    print(f'Packaged {len(files)} files: {release} ({release.stat().st_size / 1048576:.1f} MiB)')
    if not (dist / 'THIRD_PARTY_NOTICES.txt').is_file():
        print('WARNING: No third-party notices supplied. Review licenses before distribution.')
    return release


if __name__ == '__main__':
    package()
