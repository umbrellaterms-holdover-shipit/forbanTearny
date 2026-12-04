import importlib.util
import random
import tempfile
import unittest
from pathlib import Path

from forbantearny.language import seed_words, word_model, propose_word


class WordTests(unittest.TestCase):
    def test_seed_words(self):
        self.assertEqual(seed_words('River, RIVER! 3.14 dog-like'), ['river', 'river'])

    def test_feedback(self):
        base = word_model(['river', 'ripple'])
        positive = word_model(['river', 'ripple'], [('river', True)])
        negative = word_model(['river', 'ripple'], [('river', False)])
        self.assertGreater(positive['ri']['v'], base['ri']['v'])
        self.assertLess(negative['ri']['v'], base['ri']['v'])
        self.assertEqual(negative['ri']['p'], base['ri']['p'])

    def test_novelty_and_seeded_random(self):
        seeds = ['river', 'ripple', 'riddle', 'ride', 'rider']
        model = word_model(seeds, order=1)
        a = propose_word(model, rng=random.Random(9), exclude=seeds)
        b = propose_word(model, rng=random.Random(9), exclude=seeds)
        self.assertIsNotNone(a)
        self.assertEqual(a, b)
        self.assertNotIn(a, seeds)
        self.assertTrue(4 <= len(a) <= 12)

    def test_impossible_bounded(self):
        self.assertIsNone(propose_word(word_model(['cat']), exclude=['cat'], attempts=4))

    def test_invalid(self):
        for seeds, order in [([], 2), (['ABC'], 2), (['cat'], 0)]:
            with self.assertRaises(ValueError):
                word_model(seeds, order=order)

    def test_persistent_experiment(self):
        path = Path(__file__).resolve().parents[1] / 'scratch' / 'language' / 'word_garden.py'
        spec = importlib.util.spec_from_file_location('word_garden', path)
        demo = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(demo)
        with tempfile.TemporaryDirectory() as d:
            choices = iter(['', 's', 'q'])
            demo.main(directory=d, input_fn=lambda _: next(choices), output_fn=lambda _: None, rng=random.Random(4))
            entries = demo.load_feedback(d)
            self.assertEqual([e['accepted'] for e in entries], [True, False])
            choices = iter(['', 'q'])
            demo.main(directory=d, input_fn=lambda _: next(choices), output_fn=lambda _: None, rng=random.Random(4))
            entries = demo.load_feedback(d)
            self.assertEqual(len(entries), 3)
            self.assertEqual(len({e['word'] for e in entries}), 3)

    def test_recording(self):
        import numpy as np
        from forbantearny.audio import read_wav
        path = Path(__file__).resolve().parents[1] / 'scratch' / 'language' / 'word_garden.py'
        spec = importlib.util.spec_from_file_location('word_garden', path)
        demo = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(demo)
        with tempfile.TemporaryDirectory() as d:
            choices = iter(['r', 'q'])
            demo.main(directory=d, input_fn=lambda _: next(choices), output_fn=lambda _: None,
                      rng=random.Random(4), recorder=lambda **kw: (np.zeros(80, dtype=np.float32), 8000))
            entry, = demo.load_feedback(d)
            samples, rate = read_wav(Path(d) / entry['recording'])
            self.assertTrue(entry['accepted'])
            self.assertEqual((len(samples), rate), (80, 8000))
