import unittest
import numpy as np
from waves.chaos.keflex import Keflex
from forbantearny.playground import keflex_adapter as adapter
from forbantearny.playground.registry import new_instance, invoke


class KeflexEmbeddingTest(unittest.TestCase):
    def test_exact_vectors_independence_and_nonmutation(self):
        state = adapter.create()
        adapter.bits(state, 3)
        adapter.ingest(state, "unrelated live state")
        before = adapter.info(state)
        result = adapter.embeddings(state, "water\nfire\nwater", 128, 2)
        reference = Keflex(np.frombuffer(adapter.SAMPLE, dtype=np.uint8).copy(), offset_by_clock=False)
        reference.setstate((2, 0, 0))
        reference.ingest("water")
        self.assertEqual(result["vectors"][0], [reference.random() for _ in range(128)])
        self.assertEqual(result["vectors"][0], result["vectors"][2])
        self.assertEqual(result["distances"][0][2], 0)
        self.assertEqual(adapter.info(state), before)
        swapped = adapter.embeddings(state, "fire\nwater", 128, 2)
        self.assertEqual(swapped["vectors"][0], result["vectors"][1])
        self.assertEqual(swapped["vectors"][1], result["vectors"][0])

    def test_window_equivalence_for_padding_rotation_and_wrap(self):
        for original in (b"x", b"abc", bytes(range(256))):
            for offset in (0, len(original) - 1):
                for word in ("water", "é", "longer" * 20):
                    reference = Keflex(np.frombuffer(original, dtype=np.uint8).copy(), offset_by_clock=False)
                    reference.setstate((offset, 0, 0))
                    reference.ingest(word)
                    expected = [reference.random() for _ in range(128)]
                    self.assertEqual(adapter._embedding_draws(original, word, 128, offset), expected)

    def test_geometry(self):
        state = adapter.create()
        for metric in ("euclidean", "cosine"):
            result = adapter.embeddings(state, "water\nwaters\nfire", 64, 0, metric)
            matrix = np.array(result["distances"])
            np.testing.assert_allclose(matrix, matrix.T)
            np.testing.assert_allclose(np.diag(matrix), 0)
            self.assertEqual(np.asarray(result["points"]).shape, (3, 2))
            self.assertAlmostEqual(result["retained"], 1)
            self.assertAlmostEqual(result["stress"], 0, places=6)
        singleton = adapter.embeddings(state, "water")
        self.assertEqual(singleton["points"], [[0.0, 0.0]])
        self.assertEqual(singleton["stress"], 0)
        duplicate = adapter.embeddings(state, "water\nwater")
        self.assertEqual(duplicate["distances"], [[0, 0], [0, 0]])

    def test_validation_and_registry(self):
        state = adapter.create()
        for args in [("",), ("x", 513), ("x", 1, -1), ("x", 1, 0, "unknown"), ("\n".join(["x"]*33),)]:
            with self.assertRaises(ValueError):
                adapter.embeddings(state, *args)
        session = {}
        new_instance(session, "keflex", "toy")
        result = invoke(session, "toy", "embeddings", ["water\nfire", 16])
        self.assertEqual(len(result["vectors"][0]), 16)


if __name__ == "__main__":
    unittest.main()
