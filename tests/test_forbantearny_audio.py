import io
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
import wave

import numpy as np
from forbantearny.audio import (as_samples, pcm16, from_pcm16, wav_bytes, from_wav_bytes,
                                read_wav, write_wav, gain, to_mono, record, play)


class AudioTests(unittest.TestCase):
    def test_pcm_extremes(self):
        x = np.array([-2., -1., -.5, 0., .5, 1., 2.])
        p = pcm16(x)
        np.testing.assert_array_equal(p, [-32768, -32768, -16384, 0, 16384, 32767, 32767])
        np.testing.assert_array_equal(pcm16(from_pcm16(p)), p)

    def test_bad_samples(self):
        for x in ([1, 2], [float('nan')], [float('inf')], [1e300], [[[]]], np.empty((2, 0)), [1j]):
            with self.subTest(x=x), self.assertRaises(ValueError):
                as_samples(x)
        with self.assertRaises(ValueError):
            from_pcm16(np.array([3], dtype=np.int32))

    def test_mono_stereo_roundtrip(self):
        for x in (np.array([-.2, .25, .5]), np.array([[.1, .2], [.3, -.4]])):
            data = wav_bytes(x, 16000)
            y, sr = from_wav_bytes(data)
            self.assertEqual(y.shape, x.shape)
            self.assertEqual(y.dtype, np.float32)
            self.assertEqual(sr, 16000)
            np.testing.assert_allclose(x, y, atol=1/32768)

    def test_file_roundtrip(self):
        with tempfile.TemporaryDirectory() as root:
            x = np.linspace(-.5, .5, 200)
            path = write_wav(Path(root) / 'nested' / 'clip.wav', x, 22050)
            y, rate = read_wav(path)
            self.assertEqual(rate, 22050)
            np.testing.assert_allclose(x, y, atol=1/32768)

    def test_bad_wav_and_rate(self):
        with self.assertRaises(ValueError):
            from_wav_bytes(wav_bytes([.1, .2], 8000)[:-1])
        for rate in (0, -1, 3.5, True):
            with self.assertRaises(ValueError):
                wav_bytes([.1], rate)
        stream = io.BytesIO()
        with wave.open(stream, 'wb') as f:
            f.setnchannels(1); f.setsampwidth(1); f.setframerate(8000); f.writeframes(b'\x80')
        with self.assertRaises(ValueError):
            from_wav_bytes(stream.getvalue())

    def test_empty_mono_and_stereo(self):
        for shape in ((0,), (0, 2)):
            x = np.empty(shape, dtype=np.float32)
            y, rate = from_wav_bytes(wav_bytes(x, 8000))
            self.assertEqual(y.shape, shape)
            self.assertEqual(rate, 8000)

    def test_processing(self):
        x = np.array([[.5, .25], [-.25, .25]], dtype=np.float32)
        y, rate = gain(*to_mono(x, 8000), factor=4)
        self.assertEqual(rate, 8000)
        np.testing.assert_array_equal(y, [1.5, 0])
        np.testing.assert_array_equal(x, [[.5, .25], [-.25, .25]])
        with self.assertRaises(ValueError):
            gain(x, 8000, factor=float('inf'))

    def test_mock_devices(self):
        fake = Mock()
        fake.rec.return_value = np.full((4, 1), .5, dtype=np.float32)
        with patch.dict(sys.modules, {'sounddevice': fake}), patch('forbantearny.audio.devices.load_config', return_value={'audio': {'sample_rate': 8, 'input_device': 3, 'output_device': 4}}):
            x, rate = record(.5)
            self.assertEqual((x.shape, rate), ((4,), 8))
            fake.rec.assert_called_once_with(4, samplerate=8, channels=1, dtype='float32', device=3, blocking=True)
            play([2., -2.], 12, device=7)
            args, kwargs = fake.play.call_args
            np.testing.assert_array_equal(args[0], [1., -1.])
            self.assertEqual(kwargs, {'samplerate': 12, 'device': 7, 'blocking': True})
            with self.assertRaises(ValueError):
                record(0)
            fake.play.reset_mock()
            play([], 12)
            fake.play.assert_not_called()
