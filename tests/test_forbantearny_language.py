import unittest
from unittest.mock import patch, MagicMock
from tempfile import TemporaryDirectory
from pathlib import Path
from forbantearny.language import (search_tokens, index_tokens, shingles,
    corpus_tokens, split_sentences, render_tokens, analyze, clear_nlp_cache)


class LanguageTests(unittest.TestCase):
    def tearDown(self):
        clear_nlp_cache()

    def test_search_and_index(self):
        text = "The DOG's dog-like and foo_1."
        self.assertEqual(search_tokens(text), ["dog's", 'dog', 'like', 'foo_1'])
        self.assertEqual(index_tokens(text), ['the', "dog's", 'dog', 'like', 'and', 'foo_1'])
        self.assertEqual(search_tokens(text, stopwords={'dog'}), ['the', "dog's", 'like', 'and', 'foo_1'])

    def test_shingles(self):
        self.assertEqual(shingles(['a','b','a','b'], 2), {('a','b'), ('b','a')})
        self.assertEqual(shingles([], 2), set())
        with self.assertRaises(ValueError):
            shingles(['a'], 0)

    def test_corpus(self):
        self.assertEqual(corpus_tokens('Dogs aren’t dog-like, 3.14!'), [
            ('Dogs', True, 'dogs'), ('aren’t', True, "aren't"), ('dog-like', True, 'dog-like'),
            (',', False, None), ('3.14', False, None), ('!', False, None)])

    def test_sentences_and_rendering(self):
        self.assertEqual(split_sentences('One. Two!\nThree?'), ['One.', 'Two!', 'Three?'])
        self.assertEqual(render_tokens(['One', ',', 'two', '!']), 'One, two!')

    def test_search_without_stopwords_matches_index(self):
        search, index = search_tokens, index_tokens
        text = "The dog's foo_1."
        self.assertEqual(search(text, stopwords=set()), index(text))

    def test_legacy_corpus_identity(self):
        from dumbmachine_learning.corpus.tokenizer import tokenize
        from dumbmachine_learning.models import Token
        self.assertEqual(tokenize('Foo!'), [Token('Foo', True, 'foo'), Token('!', False, None)])

    def test_nlp_config_cache_and_explicit_override(self):
        fake = MagicMock()
        with TemporaryDirectory() as tmp, patch.dict('sys.modules', {'spacy': fake}):
            (Path(tmp)/'config.toml').write_text('[nlp]\nmodel = "en_core_web_md"\n')
            analyze('one', root=tmp)
            analyze('two', root=tmp)
            fake.load.assert_called_once_with('en_core_web_md')
            analyze('three', root=tmp, model='blank:en')
            fake.blank.assert_called_once_with('en')
            clear_nlp_cache()
            analyze('four', root=tmp)
            self.assertEqual(fake.load.call_count, 2)

    def test_nlp_missing_no_fallback(self):
        fake = MagicMock()
        fake.load.side_effect = OSError('missing')
        with patch.dict('sys.modules', {'spacy': fake}):
            with self.assertRaisesRegex(OSError, 'Local spaCy model'):
                analyze('word', model='en_core_web_sm')
            fake.blank.assert_not_called()
            with self.assertRaises(ValueError):
                analyze('word', model='unknown')
