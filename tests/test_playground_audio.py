import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np
from forbantearny.playground import audio_adapter as a


class AudioToyTest(unittest.TestCase):
    def test_sample_transform_and_restore(self):
        s = a.create()
        original = s["original"].copy()
        result = a.transform(s, 2, "mono", 44100)
        self.assertEqual(result["current"]["channels"], 1)
        self.assertEqual(result["current"]["rate"], 44100)
        self.assertEqual(result["current"]["frames"], 88200)
        np.testing.assert_array_equal(s["original"], original)
        a.transform(s)
        np.testing.assert_array_equal(s["current"], original)

    def test_wav_roundtrip_and_exclusive_save(self):
        s = a.create()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "fixture.wav"
            a.save(s, path)
            with self.assertRaises(FileExistsError):
                a.save(s, path)
            a.load(s, path)
            self.assertEqual(s["current"].shape, (44100, 2))
            self.assertEqual(s["rate"], 22050)

    def test_preview_and_clipping(self):
        s = a.create()
        m = a.info(s, .5, .05)["current"]
        self.assertAlmostEqual(m["preview_start"], .5, places=3)
        self.assertAlmostEqual(m["preview_end"], .55, places=3)
        self.assertLessEqual(len(m["envelope"][0]), 256)
        self.assertGreater(a.transform(s, 4)["current"]["over_range_samples"], 0)

    def test_mock_device_io_and_limits(self):
        s = a.create()
        with patch("forbantearny.audio.record", return_value=(np.zeros(8000,dtype=np.float32),8000)) as rec:
            a.record(s, 1, 8000, 1, 3)
            rec.assert_called_once_with(seconds=1.0,sample_rate=8000,channels=1,device=3)
        with patch("forbantearny.audio.play") as play:
            a.play(s, 2, .15)
            self.assertEqual(play.call_args.kwargs["device"], 2)
            self.assertEqual(len(play.call_args.args[0]), 8000)
        with self.assertRaises(ValueError):
            a.record(s, 11)
        with self.assertRaises(ValueError):
            a.transform(s, 5)


if __name__ == "__main__":
    unittest.main()
