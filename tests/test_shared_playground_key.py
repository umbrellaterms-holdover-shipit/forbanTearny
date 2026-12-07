import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import patch
from forbantearny.config import read_api_key

class SharedKeyTest(TestCase):
    def test_precedence(self):
        with TemporaryDirectory() as folder, patch.dict(os.environ, {"OPENROUTER_API_KEY": ""}):
            root = Path(folder)
            self.assertIsNone(read_api_key(root=root))
            (root/"config.toml").write_text("[llm]\nkey_file = 'legacy.key'\n")
            (root/"legacy.key").write_text("fixture-legacy")
            self.assertEqual(read_api_key(root=root),"fixture-legacy")
            (root/".local-secrets").mkdir()
            (root/".local-secrets/openrouter.key").write_text("fixture-shared")
            self.assertEqual(read_api_key(root=root),"fixture-shared")
            with patch.dict(os.environ, {"OPENROUTER_API_KEY":"fixture-env"}):
                self.assertEqual(read_api_key(root=root),"fixture-env")
                self.assertEqual(read_api_key(root=root,explicit="fixture-explicit"),"fixture-explicit")
