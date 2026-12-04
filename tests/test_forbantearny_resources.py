import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from forbantearny.config import project_root, load_config, resource_path, read_api_key
from forbantearny.resources import model_inventory


class ResourceTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        env = patch.dict(os.environ, {}, clear=True)
        env.start()
        self.addCleanup(env.stop)

    def test_defaults_have_no_side_effects(self):
        self.assertEqual(load_config(self.root), {})
        self.assertEqual(resource_path('models', root=self.root), self.root / 'apex-ignore/models')
        self.assertEqual(list(self.root.iterdir()), [])

    def test_path_precedence(self):
        (self.root / 'config.toml').write_text('[paths]\nmodels = "assets"\n')
        self.assertEqual(resource_path('models', root=self.root), self.root / 'assets')
        os.environ['FORBANTEARNY_MODELS'] = 'override'
        self.assertEqual(resource_path('models', root=self.root), self.root / 'override')
        self.assertEqual(resource_path('models', root=self.root, override='explicit'), self.root / 'explicit')

    def test_root_environment(self):
        os.environ['FORBANTEARNY_ROOT'] = str(self.root)
        self.assertEqual(project_root(), self.root)
        self.assertEqual(project_root(self.root / 'other'), self.root / 'other')

    def test_nested_discovery(self):
        (self.root / 'config.toml').write_text('')
        child = self.root / 'scratch' / 'nested'
        child.mkdir(parents=True)
        with patch('forbantearny.config.Path.cwd', return_value=child):
            self.assertEqual(project_root(), self.root)

    def test_key_precedence(self):
        self.assertIsNone(read_api_key(root=self.root))
        (self.root / 'openrouter.key').write_text('file-key\n')
        self.assertEqual(read_api_key(root=self.root), 'file-key')
        os.environ['OPENROUTER_API_KEY'] = 'env-key'
        self.assertEqual(read_api_key(root=self.root), 'env-key')
        self.assertEqual(read_api_key(root=self.root, explicit='explicit'), 'explicit')

    def test_inventory_missing_partial_present(self):
        with patch('forbantearny.resources.find_spec', return_value=None):
            rows = model_inventory(root=self.root)
            self.assertEqual(len(rows), 20)
            self.assertFalse(any(row['available'] for row in rows))
            path = self.root / 'apex-ignore/models' / 'whisper-tiny.en-ct2'
            path.mkdir(parents=True)
            for file in ('model.bin', 'config.json', 'tokenizer.json'):
                (path / file).write_bytes(b'x')
            (path / 'tokenizer.json').write_bytes(b'')
            self.assertFalse(model_inventory(root=self.root)[0]['available'])
            (path / 'tokenizer.json').write_bytes(b'x')
            self.assertTrue(model_inventory(root=self.root)[0]['available'])

    def test_spacy_is_not_imported(self):
        with patch('forbantearny.resources.find_spec', return_value=object()):
            self.assertTrue(all(r['available'] for r in model_inventory(root=self.root) if r['engine'] == 'spacy'))

    def test_invalid_path(self):
        with self.assertRaises(ValueError):
            resource_path('unknown', root=self.root)
        with self.assertRaises(ValueError):
            resource_path('models', root=self.root, override='')


if __name__ == '__main__':
    unittest.main()
