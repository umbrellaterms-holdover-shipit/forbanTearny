import importlib.util
from pathlib import Path
import unittest

import numpy as np

spec = importlib.util.spec_from_file_location('sweep', Path(__file__).resolve().parents[1] / 'apps/gensound/gensound3.py')
sweep = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sweep)


class SweepTests(unittest.TestCase):
    def test_common_period(self):
        self.assertEqual(sweep.phase_period(44100, (400, 404)), 11025)
        self.assertEqual(sweep.phase_period(100, (2.5, 5)), 40)

    def test_sweep_matches_original_mix(self):
        rate = 100
        f = (4, 6)
        frames = np.arange(rate)
        p = np.clip((frames // 10 - 1) / 10, 0, 1)
        p[:10] = .5
        raw = np.sin(2 * np.pi * frames[:, None] * np.array(f) / rate)
        c, s = np.cos(p * np.pi / 2), np.sin(p * np.pi / 2)
        expected = np.column_stack((raw[:, 0] * c + raw[:, 1] * s, raw[:, 0] * s + raw[:, 1] * c))
        for chunk in (7, 16, 100):
            actual = np.concatenate(list(sweep.blocks(1, rate, f, chunk)))
            np.testing.assert_allclose(actual, expected, atol=1e-6)

    def test_capture_and_repeat(self):
        raw = np.arange(24, dtype=np.float32).reshape(12, 2)
        audio = sweep.excerpt([raw[:3], raw[3:]], 4, 10, 1)
        expected = raw[4:8] * (.95 / raw[4:8].max())
        np.testing.assert_allclose(audio, np.tile(expected, (3, 1)))
        self.assertIsNone(sweep.excerpt([raw[:7]], 4, 10, 1))

    def test_silence_and_no_minimum(self):
        raw = np.zeros((8, 2), dtype=np.float32)
        np.testing.assert_array_equal(sweep.excerpt([raw], 4, 10, 0), raw[:4])

    def test_main_export(self):
        from tempfile import TemporaryDirectory
        from unittest.mock import patch
        from forbantearny.audio import read_wav
        with TemporaryDirectory() as folder:
            target = Path(folder) / 'capture.wav'
            original_write = sweep.write_wav
            with patch.multiple(sweep, SECONDS=1, DUMP=True, MIN_DUMP_SECONDS=1,
                                SAMPLE_RATE=100, CHUNK=7, FREQUENCIES=(4, 6)), \
                 patch.object(sweep, 'play_chunks', side_effect=lambda blocks, rate: list(blocks)), \
                 patch.object(sweep, 'write_wav', side_effect=lambda name, audio, rate: original_write(target, audio, rate)):
                sweep.main()
            audio, rate = read_wav(target)
            self.assertEqual((audio.shape, rate), ((100, 2), 100))
            self.assertLessEqual(float(np.max(np.abs(audio))), .951)
