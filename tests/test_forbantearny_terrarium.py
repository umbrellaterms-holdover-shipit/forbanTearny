import importlib.util
from pathlib import Path
import random
import unittest

import numpy as np
from forbantearny.audio import crossfade, estimate_pitch, rms, shift_speed

path = Path(__file__).resolve().parents[1] / 'scratch/gensound/sound_terrarium.py'
spec = importlib.util.spec_from_file_location('sound_terrarium', path)
toy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(toy)


def sine(hz, frames=4096):
    return .2 * np.sin(np.arange(frames) * 2 * np.pi * hz / toy.RATE)


class TerrariumTests(unittest.TestCase):
    def test_rms(self):
        self.assertEqual(rms(np.empty(0)), 0)
        self.assertAlmostEqual(rms(np.array([[.3, -.4], [.3, -.4]])), np.sqrt(.125))
        with self.assertRaises(ValueError):
            rms([float('nan')])

    def test_pitch_fundamental_and_harmonics(self):
        for f in (70, 110, 220, 440, 590):
            with self.subTest(f=f):
                hz, confidence = estimate_pitch(sine(f) + .7*sine(f*2), toy.RATE)
                self.assertAlmostEqual(hz, f, delta=1)
                self.assertGreater(confidence, .9)
        x = sine(180) + 1.5*sine(360)
        self.assertAlmostEqual(estimate_pitch(np.column_stack((x,x)), toy.RATE)[0], 180, delta=1)

    def test_unvoiced_and_short(self):
        for x in (np.empty(0), np.zeros(4096), np.full(4096,.5),
                  sine(220, 30), np.random.default_rng(4).normal(0,.1,4096)):
            self.assertIsNone(estimate_pitch(x, toy.RATE)[0])
        with self.assertRaises(ValueError):
            estimate_pitch(sine(220), toy.RATE, min_hz=900)

    def test_crossfade_equal_power_and_layout(self):
        a = np.column_stack((np.ones(5), np.zeros(5)))
        b = np.column_stack((np.zeros(5), np.ones(5)))
        out, rate = crossfade(a,1000,b,1000,3)
        self.assertEqual((out.shape,rate), ((7,2),1000))
        np.testing.assert_allclose(np.sum(out**2, axis=1),1,atol=1e-6)
        np.testing.assert_allclose(out[3],np.sqrt(.5),atol=1e-6)
        np.testing.assert_array_equal(a[:,0],1)

    def test_crossfade_edge_cases(self):
        a = np.array([.5]); b = np.array([.5])
        self.assertAlmostEqual(crossfade(a,1000,b,1000,100)[0][0],np.sqrt(.5))
        np.testing.assert_array_equal(crossfade(a,1000,b,1000,0)[0],[.5,.5])
        np.testing.assert_array_equal(crossfade(np.empty(0),1000,b,1000)[0],b)
        for rate,other in ((2000,b),(1000,np.ones((1,2)))):
            with self.assertRaises(ValueError):
                crossfade(a,1000,other,rate)
        with self.assertRaises(ValueError):
            crossfade(a,1000,b,1000,-1)

    def test_speed(self):
        x = sine(180, 8192)
        for factor in (.5,2.):
            out,rate = shift_speed(x,toy.RATE,factor)
            self.assertEqual(rate,toy.RATE)
            self.assertEqual(len(out),len(x)/factor)
            self.assertAlmostEqual(estimate_pitch(out,rate)[0],180*factor,delta=1)
        with self.assertRaises(ValueError):
            shift_speed(x,toy.RATE,0)

    def test_navigation(self):
        p, *_ = toy.voice_position(sine(110))
        q, *_ = toy.voice_position(sine(330))
        r, *_ = toy.voice_position(.2*sine(110))
        self.assertGreater(q[0],p[0]); self.assertGreater(r[1],p[1])
        self.assertIsNone(toy.voice_position(np.zeros(4096))[0])

    def test_birth_and_contact(self):
        rng = random.Random(7)
        a = toy.creature(0,sine(220),(100,100),rng)
        b = toy.creature(1,sine(330),(100,100),rng)
        a['age'] = b['age'] = 3
        a['vel'][:] = b['vel'][:] = 0
        creatures = [a,b]
        pairs,next_id,born = toy.advance(creatures,0,set(),2,rng)
        self.assertEqual(len(born),1)
        self.assertEqual(born[0]['parents'],(0,1))
        self.assertEqual(born[0]['generation'],1)
        self.assertLessEqual(len(born[0]['clip']),toy.MAX_SECONDS*toy.RATE)
        self.assertEqual(toy.advance(creatures,0,pairs,next_id,rng)[2],[])
        touches,entered = toy.encounters(creatures,np.array([100,100]),set())
        self.assertEqual(len(entered),3)
        self.assertEqual(toy.encounters(creatures,np.array([100,100]),touches)[1],[])

    def test_bounds_population_and_seed(self):
        rng = random.Random(12)
        world = toy.seed_world(rng)
        self.assertEqual(len(world),toy.START_COUNT)
        world = [toy.creature(i,sine(220),(24,24),rng) for i in range(toy.MAX_COUNT)]
        for c in world:
            c['age'] = 3; c['vel'][:] = -20
        _,_,born = toy.advance(world,.05,set(),toy.MAX_COUNT,rng)
        self.assertEqual(born,[])
        self.assertTrue(all(np.all(c['pos'] >=24) for c in world))
        self.assertTrue(all(np.isfinite(c['clip']).all() for c in world))


if __name__ == '__main__':
    unittest.main()
