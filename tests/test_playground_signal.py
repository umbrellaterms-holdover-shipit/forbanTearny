import unittest
import importlib.util
import numpy as np
from forbantearny.playground import signal_adapter as s
from forbantearny.audio import crossfade


class SignalTest(unittest.TestCase):
    def test_spectrum_and_pitch(self):
        state=s.create()
        r=s.spectrum(state)
        self.assertLess(abs(r["fft_peak_hz"]-220),r["bin_hz"])
        self.assertAlmostEqual(r["pitch_hz"],220,delta=2)
        s.sample(state,"silence")
        self.assertIsNone(s.spectrum(state)["pitch_hz"])

    def test_centroid_signed(self):
        state=s.create()
        x=np.zeros(64,dtype=np.float32);x[0]=1
        state["clip"]=(x,22050,"impulse")
        r=s.centroid(state,0,64,64,1,"absolute")
        np.testing.assert_allclose(r["points"],[[0,-1]],atol=1e-8)
        x[0]=-1
        np.testing.assert_allclose(s.centroid(state,0,64,64,1,"signed")["points"],[[0,1]],atol=1e-8)

    @unittest.skipUnless(importlib.util.find_spec("pywt"),"existing PyWavelets required")
    def test_wavelets(self):
        r=s.wavelets(s.create())
        self.assertEqual(len(r["frequencies"]),48)
        self.assertEqual(len(r["relative_db"][0]),128)
        self.assertTrue(np.isfinite(r["relative_db"]).all())

    def test_composition(self):
        state=s.composition()
        s.join(state,150)
        a,ar,_=state["a"];b,br,_=state["b"]
        ref,_=crossfade(a,ar,b,br,150)
        np.testing.assert_array_equal(state["result"][0],ref)
        self.assertAlmostEqual(s.comp_info(state)["overlap_ms"],150,delta=.1)

    def test_bounds(self):
        with self.assertRaises(ValueError):
            s.spectrum(s.create(),30)
        with self.assertRaises(ValueError):
            s.centroid(s.create(),0,9000)
