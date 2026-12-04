import importlib.util
from pathlib import Path
import sys
import unittest
from unittest.mock import MagicMock, patch

import numpy as np
from forbantearny.audio import stereo_tone, loop_tone, pan_stereo, play_chunks

ROOT = Path(__file__).resolve().parents[1]


def script(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / 'apps/gensound' / (name + '.py'))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


class ToneTests(unittest.TestCase):
    def test_phase_continuity(self):
        a, phase = stereo_tone(37, 8000, (400, 404))
        b, _ = stereo_tone(53, 8000, (400, 404), phase)
        full, _ = stereo_tone(90, 8000, (400, 404))
        np.testing.assert_allclose(np.concatenate([a, b]), full, atol=1e-6)

    def test_frequency_change_keeps_phase(self):
        _, phase = stereo_tone(33, 8000, (400, 404))
        b, _ = stereo_tone(9, 8000, (300, 305), phase)
        np.testing.assert_allclose(b[0], np.sin(phase), atol=1e-6)

    def test_loop_matches_legacy_math(self):
        frames, rate = 83, 8000
        freqs = np.array([400, 404])
        adjusted = np.round(freqs * frames / rate) * rate / frames
        expected = np.sin(2*np.pi*np.arange(frames)[:, None]*adjusted/rate)
        np.testing.assert_allclose(loop_tone(frames, rate, freqs), expected, atol=1e-6)

    def test_pan(self):
        a = np.ones((8, 2), dtype=np.float32)
        np.testing.assert_allclose(pan_stereo(a, 0), np.tile([1, 0], (8, 1)))
        np.testing.assert_allclose(pan_stereo(a, .5), np.sqrt(.5))
        np.testing.assert_array_equal(a, 1)
        with self.assertRaises(ValueError):
            pan_stereo(a, 2)

    def test_scripts_exact_duration_and_multiple_loop_wrap(self):
        live = script('gensound1')
        cached = script('gensound2')
        a = np.concatenate(list(live.blocks([(0.5, 2, 3, .5)], 20, 6)))
        self.assertEqual(a.shape, (10, 2))
        b = np.array([[.1, .2], [.3, .4]], dtype=np.float32)
        out = np.concatenate(list(cached.blocks(b, [(0.5, 0)], 20, 7)))
        np.testing.assert_allclose(out[:, 0], np.tile(b[:, 0], 5))
        np.testing.assert_array_equal(out[:, 1], 0)

    def test_output_stream_and_underflow(self):
        sd = MagicMock()
        stream = sd.OutputStream.return_value.__enter__.return_value
        stream.write.return_value = False
        with patch.dict(sys.modules, {'sounddevice': sd}):
            play_chunks([np.ones((4, 2), dtype=np.float32)*2], 8000)
            np.testing.assert_array_equal(stream.write.call_args.args[0], 1)
            stream.write.return_value = True
            with self.assertRaisesRegex(RuntimeError, 'underflow'):
                play_chunks([np.zeros((4, 2), dtype=np.float32)], 8000)
        self.assertEqual(sd.OutputStream.return_value.__exit__.call_count, 2)
