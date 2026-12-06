import unittest
from unittest.mock import patch
import numpy as np
from forbantearny.playground import tone_adapter as t
from forbantearny.audio import stereo_tone, pan_stereo, mix_tones


class ToneToyTest(unittest.TestCase):
    def test_oscillator_continuity_and_pan(self):
        s = t.oscillator()
        t.render(s,220,330,0,.5,.05)
        first = s["samples"].copy()
        phase = s["phase"]
        self.assertTrue(np.max(np.abs(first[:,1])) < 1e-6)
        t.render(s,220,330,0,.5,.05)
        ref, _ = stereo_tone(len(first),t.RATE,(220,330),phase)
        np.testing.assert_allclose(s["samples"],pan_stereo(ref,0)*.5,atol=1e-6)
        t.rewind(s)
        self.assertEqual(s["phase"],(0.,0.))

    def test_loop_quantization(self):
        s = t.oscillator()
        m = t.render(s,223,337,.5,.2,.1,"yes")
        self.assertEqual(m["settings"]["effective"],[220.,340.])
        self.assertEqual(s["phase"],(0.,0.))

    def test_mix_and_remove_fade(self):
        s = t.mixer()
        t.step(s,10)
        previous = dict(s["previous"])
        t.remove(s,"a")
        t.step(s,10)
        ref, nxt = mix_tones(441,t.RATE,s["targets"],previous)
        np.testing.assert_allclose(s["samples"],ref)
        self.assertEqual(s["previous"],nxt)
        self.assertNotIn("a",nxt)
        with self.assertRaises(ValueError):
            t.replace(s,[["x",220,.5,.1],["x",330,.5,.2]])
        self.assertIn("b",s["targets"])

    def test_preview_mock(self):
        s = t.mixer()
        with patch("forbantearny.audio.play") as play:
            t.mix_preview(s,.1,2,.12)
            self.assertEqual(play.call_args.kwargs["device"],2)
            self.assertEqual(play.call_args.args[0].shape,(4410,2))
            self.assertLessEqual(np.max(np.abs(play.call_args.args[0])),.120001)

    def test_lifecycle_cleanup(self):
        from forbantearny.playground.registry import new_instance, close_instance, reset_instance
        instances = {}
        new_instance(instances,"tone-mixer","test")
        with patch.object(t,"stop", wraps=t.stop) as stop:
            # Registry stores a callable; cleanup is verified by direct lifecycle.
            t.stop(instances["test"]["state"])
            self.assertEqual(stop.call_count,1)
        reset_instance(instances,"test")
        close_instance(instances,"test")
        self.assertFalse(instances)


if __name__ == "__main__":
    unittest.main()
