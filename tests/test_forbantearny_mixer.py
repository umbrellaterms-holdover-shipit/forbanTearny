import importlib.util
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import numpy as np
from forbantearny.audio import mix_tones


def load(name):
    path = Path(__file__).resolve().parents[1] / 'apps/gensound' / (name + '.py')
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class MixerTests(unittest.TestCase):
    def test_constant_mix_and_phase(self):
        targets = {'a': (4., 0., .5), 'b': (6., 1., .25)}
        _, state = mix_tones(10, 100, targets)
        block, new = mix_tones(13, 100, targets, state)
        frames = np.arange(10, 23)
        expected = np.column_stack((.5*np.sin(2*np.pi*4*frames/100), .25*np.sin(2*np.pi*6*frames/100)))
        np.testing.assert_allclose(block, expected, atol=1e-7)
        self.assertNotEqual(state, new)
        self.assertEqual(targets['a'], (4., 0., .5))

    def test_ramp_and_removal(self):
        target = {'x': (10., .5, .5)}
        block, state = mix_tones(11, 100, target)
        expected = np.sin(np.arange(11)*2*np.pi/10)*np.linspace(0, .5, 11)/np.sqrt(2)
        np.testing.assert_allclose(block[:, 0], expected, atol=1e-7)
        fade, new = mix_tones(7, 100, {}, state)
        self.assertAlmostEqual(float(fade[0, 0]), float(np.sin(11*2*np.pi/10)*.5/np.sqrt(2)), places=6)
        self.assertEqual(new, {})
        np.testing.assert_array_equal(fade[-1], [0, 0])
        silence, _ = mix_tones(7, 100, {}, new)
        self.assertFalse(np.any(silence))

    def test_invalid_target(self):
        for target in ((60, 0, .5), (4, 2, .5), (4, 0, float('nan'))):
            with self.assertRaises(ValueError):
                mix_tones(5, 100, {'a': target})

    def test_json_lock_and_invalid_snapshots(self):
        live = load('gensound6')
        with TemporaryDirectory() as folder:
            p = Path(folder)/'oscillators.json'
            self.assertIsNone(live.read_targets(p, 100))
            row = dict(id='node1', frequency=10, balance=.2, amplitude=.3)
            p.write_text(json.dumps([row]))
            self.assertEqual(live.read_targets(p, 100), {'node1': (10., .2, .3)})
            lock = p.with_suffix('.json.lock')
            lock.touch()
            self.assertIsNone(live.read_targets(p, 100))
            lock.unlink()
            for data in ('{', json.dumps([row, row]), json.dumps([dict(row, amplitude=2)]), 'null'):
                p.write_text(data)
                self.assertIsNone(live.read_targets(p, 100))
            p.write_text('[]')
            self.assertEqual(live.read_targets(p, 100), {})

    def test_live_retains_last_good_state(self):
        live = load('gensound6')
        with patch.object(live, 'POLL_SECONDS', 0), patch.object(live, 'read_targets', side_effect=[{'a':(10.,0.,.5)}, None, {}, None]):
            stream = live.blocks(Path('unused'), 100, 11)
            self.assertTrue(np.any(next(stream)))
            self.assertTrue(np.any(next(stream)))
            self.assertTrue(np.any(next(stream)))
            self.assertFalse(np.any(next(stream)))

    def test_scripted_duration_and_export(self):
        script = load('gensound5')
        with TemporaryDirectory() as folder:
            path = Path(folder)/'session.wav'
            with patch.multiple(script, SAMPLE_RATE=1000, CHUNK=31, OUTPUT=path), patch.object(script, 'play_chunks', side_effect=lambda chunks, rate: list(chunks)):
                script.main()
            from forbantearny.audio import read_wav
            audio, rate = read_wav(path)
            self.assertEqual((len(audio), rate), (9000, 1000))
            self.assertEqual(audio.shape[1], 2)
            self.assertTrue(np.any(audio))
