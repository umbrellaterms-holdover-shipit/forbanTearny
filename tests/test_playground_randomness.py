import unittest
from forbantearny.playground import randomness_adapter as r


class RandomnessTest(unittest.TestCase):
    def test_constant_stream(self):
        s = r.create()
        r.sample(s, "zero")
        result = r.compare(s, 32, 8, 1)
        k = result["keflex"]
        self.assertEqual(k["values"], [0.0] * 32)
        self.assertEqual(k["histogram"], [32] + [0] * 7)
        self.assertIsNone(k["lag1"])
        self.assertEqual(k["unique"], 1)

    def test_repeatable_comparison(self):
        s = r.create()
        r.sample(s, "ramp")
        first = r.compare(s, 128, 16, 42, 3)
        self.assertEqual(first, r.compare(s, 128, 16, 42, 3))
        changed = r.compare(s, 128, 16, 42, 3, "water")
        self.assertEqual(first["standard"], changed["standard"])
        self.assertNotEqual(first["keflex"], changed["keflex"])
        for key in ("standard", "keflex"):
            self.assertEqual(sum(first[key]["histogram"]), 128)
            self.assertTrue(all(0 <= v < 1 for v in first[key]["values"]))

    def test_diagnostics(self):
        data = r.summarize([0.0, 0.5, 0.0, 0.5], 4)
        self.assertEqual(data["mean"], 0.25)
        self.assertEqual(data["stddev"], 0.25)
        self.assertAlmostEqual(data["lag1"], -1)

    def test_validation(self):
        s = r.create()
        for args in [(1,), (4097,), (5, 3), (5, 4, -1), (5, 4, 0, len(s["data"]))]:
            with self.assertRaises(ValueError):
                r.compare(s, *args)


if __name__ == "__main__":
    unittest.main()
