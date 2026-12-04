"""Synthetic recovery fixtures; no access to the original repositories required."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / 'scripts/recover_assets.py'
spec = importlib.util.spec_from_file_location('recover_assets', SCRIPT)
recovery = importlib.util.module_from_spec(spec)
spec.loader.exec_module(recovery)


class AssetLayoutTests(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.code = Path(temp.name).resolve()
        self.root = self.code / 'forbanTearny'
        self.root.mkdir()
        self.put('forbanTearny/pyproject.toml', b'[project]\nname="forbanTearny"\n')
        self.put('forbanTearny/config.toml', b'[paths]\nassets="assets"\n')
        self.put('forbanTearny/migration-map.json', b'{}')

    def put(self, name, data):
        p = self.code / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)
        return p

    def run_recovery(self):
        with patch.object(recovery, 'START_DIRECTORY', self.root), patch.object(recovery, 'SOURCE_DIRECTORY', self.code), patch.dict('os.environ', {}, clear=True), contextlib.redirect_stdout(io.StringIO()):
            recovery.main()
        return json.loads((self.root / 'apex-ignore/asset_recovery_report.json').read_text())

    def test_migrate_local_resources_and_frontend(self):
        for old, new in recovery.LOCAL_FILES.items():
            self.put('forbanTearny/' + old, old.encode())
        old = self.put('forbanTearny/assets/character_lab/frontend/src/main.tsx', b'jsx')
        private = self.put('forbanTearny/assets/character_lab/frontend/.env', b'local')
        unknown = self.put('forbanTearny/assets/violint/other.wav', b'other')
        self.run_recovery()
        for old_name, new in recovery.LOCAL_FILES.items():
            self.assertFalse((self.root / old_name).exists())
            self.assertEqual((self.root / new).read_bytes(), old_name.encode())
        self.assertFalse(old.exists())
        self.assertEqual((self.root / 'apps/character_lab/frontend/src/main.tsx').read_bytes(), b'jsx')
        self.assertTrue(private.exists())
        self.assertTrue(unknown.exists())
        self.assertEqual(self.run_recovery()['relocations'][0]['status'], 'excluded_local_file')

    def test_source_tree_files_and_exclusions(self):
        for name in ('package.json', 'yarn.lock', 'pnpm-lock.yaml', '.gitignore', 'Dockerfile', 'src/App.tsx', 'dist/index.html'):
            self.put('flerbyFlerb/frontend/' + name, name.encode())
        for name in ('.env', '.npmrc', 'secrets.json', 'node_modules/lib.js', '.npm-cache/_cacache/blob', 'private.key'):
            self.put('flerbyFlerb/frontend/' + name, b'private')
        self.run_recovery()
        target = self.root / 'apps/character_lab/frontend'
        for name in ('package.json', 'yarn.lock', 'pnpm-lock.yaml', '.gitignore', 'Dockerfile', 'src/App.tsx', 'dist/index.html'):
            self.assertEqual((target / name).read_bytes(), name.encode())
        for name in ('.env', '.npmrc', 'secrets.json', 'node_modules/lib.js', '.npm-cache/_cacache/blob', 'private.key'):
            self.assertFalse((target / name).exists())
            self.assertTrue((self.code / 'flerbyFlerb/frontend' / name).exists())
        self.assertTrue(all(e['status'] != 'copied' for e in self.run_recovery()['assets']))

    def test_conflict_keeps_both(self):
        old = self.put('forbanTearny/assets/wander/schema.sql', b'old')
        new = self.put('forbanTearny/assets/schemas/wander.sql', b'new')
        report = self.run_recovery()
        self.assertEqual(report['relocations'][0]['status'], 'destination_conflict')
        self.assertEqual(old.read_bytes(), b'old')
        self.assertEqual(new.read_bytes(), b'new')

    def test_identical_destination_removes_old(self):
        old = self.put('forbanTearny/assets/wander/schema.sql', b'same')
        new = self.put('forbanTearny/assets/schemas/wander.sql', b'same')
        self.run_recovery()
        self.assertFalse(old.exists())
        self.assertEqual(new.read_bytes(), b'same')

    def test_original_paths_and_ambiguous_fallback(self):
        original = self.put('nerbyVicks/src/wander/schema.sql', b'original')
        self.put('florian-diblet/a/config.yaml', b'a')
        self.put('florian-diblet/b/config.yaml', b'b')
        report = self.run_recovery()
        self.assertEqual((self.root / 'assets/schemas/wander.sql').read_bytes(), original.read_bytes())
        self.assertTrue(any(e['status'] == 'ambiguous' and e['destination'] == 'assets/configurations/model_training.yaml' for e in report['assets']))
        self.assertFalse((self.root / 'assets/configurations/model_training.yaml').exists())

    def test_linked_destination_refused(self):
        old = self.put('forbanTearny/assets/wander/schema.sql', b'old')
        outside = self.code / 'outside'
        outside.mkdir()
        try:
            (self.root / 'assets/schemas').symlink_to(outside, target_is_directory=True)
        except OSError:
            self.skipTest('Symlinks not available')
        with self.assertRaises(RuntimeError):
            self.run_recovery()
        self.assertTrue(old.exists())
        self.assertEqual(list(outside.iterdir()), [])
