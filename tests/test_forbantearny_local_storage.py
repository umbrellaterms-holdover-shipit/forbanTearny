import contextlib
import importlib.util
import io
import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from forbantearny.config import resource_path

spec = importlib.util.spec_from_file_location('migrate_local_storage', Path(__file__).resolve().parents[1] / 'scripts/migrate_local_storage.py')
migration = importlib.util.module_from_spec(spec)
spec.loader.exec_module(migration)


class LocalStorageTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.put('pyproject.toml', b'[project]\nname="forbanTearny"\n')
        self.put('config.toml', b'[paths]\n')
        env = patch.dict(os.environ, {}, clear=True)
        env.start()
        self.addCleanup(env.stop)

    def put(self, name, data):
        p = self.root / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)
        return p

    def run_migration(self):
        with contextlib.redirect_stdout(io.StringIO()):
            return migration.migrate(self.root)

    def test_defaults(self):
        for name, expected in migration.PATHS.items():
            self.assertEqual(resource_path(name, root=self.root), self.root / expected)

    def test_migration_and_repeat(self):
        for old, new in migration.MOVES.items():
            self.put(old + '/nested/file.bin', old.encode())
        self.put('apex-ignore/models/preserved.bin', b'weights')
        self.put('.apex-ignore/forbantearny-sync/baseline.json', b'state')
        self.put('openrouter.key', b'local')
        self.put('.gitignore', b'custom-rule\n')
        self.assertEqual(self.run_migration(), len(migration.MOVES))
        for old, new in migration.MOVES.items():
            self.assertFalse((self.root / old).exists())
            self.assertEqual((self.root / new / 'nested/file.bin').read_bytes(), old.encode())
        self.assertEqual((self.root / 'apex-ignore/models/preserved.bin').read_bytes(), b'weights')
        self.assertEqual((self.root / '.apex-ignore/forbantearny-sync/baseline.json').read_bytes(), b'state')
        self.assertEqual((self.root / 'openrouter.key').read_bytes(), b'local')
        ignore = (self.root / '.gitignore').read_bytes()
        self.assertIn(b'custom-rule', ignore)
        self.assertIn(b'.npm-cache/', ignore)
        self.assertEqual(self.run_migration(), 0)
        self.assertEqual(ignore, (self.root / '.gitignore').read_bytes())

    def test_conflict_preflight(self):
        src = self.put('var/a', b'old')
        dst = self.put('apex-ignore/runtime/a', b'new')
        other = self.put('data/other', b'other')
        with self.assertRaisesRegex(RuntimeError, 'Different destination'):
            self.run_migration()
        self.assertEqual(src.read_bytes(), b'old')
        self.assertEqual(dst.read_bytes(), b'new')
        self.assertTrue(other.exists())

    def test_identical_destination(self):
        src = self.put('var/a', b'same')
        dst = self.put('apex-ignore/runtime/a', b'same')
        self.assertEqual(self.run_migration(), 1)
        self.assertFalse(src.exists())
        self.assertEqual(dst.read_bytes(), b'same')

    def test_custom_override(self):
        src = self.put('var/a', b'x')
        with patch.dict(os.environ, {'FORBANTEARNY_RUNTIME': 'custom'}):
            with self.assertRaisesRegex(RuntimeError, 'Custom runtime'):
                self.run_migration()
        self.assertTrue(src.exists())

    def test_overlapping_sources(self):
        a = self.put('data/workspace/a', b'a')
        b = self.put('workspace/a', b'b')
        with self.assertRaisesRegex(RuntimeError, 'Two sources'):
            self.run_migration()
        self.assertTrue(a.exists() and b.exists())

    def test_link_refused(self):
        src = self.put('var/a', b'old')
        try:
            (self.root / 'models').symlink_to(self.root / 'var', target_is_directory=True)
        except OSError:
            self.skipTest('Symlinks unavailable')
        with self.assertRaisesRegex(RuntimeError, 'Linked path'):
            self.run_migration()
        self.assertTrue(src.exists())
