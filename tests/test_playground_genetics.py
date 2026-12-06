import tempfile
import unittest
from pathlib import Path
from forbantearny.playground import genetics_adapter as g


class GeneticsTest(unittest.TestCase):
    def test_file_mask_and_padding(self):
        s = g.create()
        s["strands"] = {"a": b"\xff", "b": b"\x00\xff", "mask": b"\xaa"}
        result = g.breed(s)
        self.assertEqual(s["child"], b"\xaa\xff")
        self.assertEqual(result["a_bits"], 4)
        self.assertEqual(result["total_bits"], 16)

    def test_seed_replay_mutation_and_save(self):
        s = g.create()
        g.breed(s, "random", 17, 70)
        first = s["child"]
        g.breed(s, "random", 17, 70)
        self.assertEqual(s["child"], first)
        self.assertEqual(g.mutate(s, 7, 3)["changed_bits"], 7)
        self.assertEqual(g.mutate(s, 7, 3)["changed_bits"], 0)
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder) / "child.bin"
            g.save(s, target)
            self.assertEqual(target.read_bytes(), first)
            with self.assertRaises(FileExistsError):
                g.save(s, target)
            with self.assertRaises(ValueError):
                g.save(s, target.with_suffix(".exe"))

    def test_extremes_and_invalid(self):
        s = g.create()
        with self.assertRaises(ValueError):
            g.mutate(s)
        g.breed(s, "random", 0, 100)
        self.assertEqual(s["child"], s["parents"][0])
        g.breed(s, "random", 0, 0)
        self.assertEqual(s["child"], s["parents"][1])
        with self.assertRaises(ValueError):
            g.breed(s, "unknown")
        g.sample(s)
        self.assertIsNone(s["child"])


if __name__ == "__main__":
    unittest.main()
