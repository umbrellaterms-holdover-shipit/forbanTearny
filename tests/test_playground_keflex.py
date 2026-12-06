import tempfile
import unittest
from pathlib import Path

import numpy as np
from waves.chaos.keflex import Keflex
from forbantearny.playground import keflex_adapter as adapter
from forbantearny.playground.registry import new_instance, invoke


class KeflexToyTest(unittest.TestCase):
    def test_exact_bits_and_rewind(self):
        state = adapter.create()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "strand.bin"
            path.write_bytes(b"\x01\x82")
            adapter.load(state, path)
            self.assertEqual(adapter.bits(state, 12)["hex"], "0x201")
            self.assertEqual(adapter.info(state)["buffered_bits"], 4)
            self.assertEqual(adapter.bits(state, 4)["hex"], "0x8")
            adapter.rewind(state)
            self.assertEqual(adapter.bits(state, 16)["hex"], "0x8201")

    def test_original_implementation_and_ingest(self):
        state = adapter.create()
        reference = Keflex(np.frombuffer(adapter.SAMPLE, dtype=np.uint8).copy(), offset_by_clock=False)
        self.assertEqual(adapter.bits(state, 3)["hex"], hex(reference.getrandbits(3)))
        buffered = adapter.info(state)["buffered_bits"]
        reference.ingest("water")
        changed = adapter.ingest(state, "water")
        self.assertEqual(changed["buffered_bits"], buffered)
        self.assertEqual(state["generator"].array.tobytes(), reference.array.tobytes())
        result = adapter.random_values(state, 32)
        self.assertEqual(result["values"], [reference.random() for _ in range(32)])
        self.assertEqual(sum(result["bins"]), 32)
        self.assertEqual(sum(result["state"]["byte_bins"]), result["state"]["bytes"])
        adapter.rewind(state)
        self.assertEqual(state["generator"].array.tobytes(), adapter.SAMPLE)

    def test_clock_replay_and_validation(self):
        state = adapter.create()
        adapter.sample(state, "clock")
        start = adapter.info(state)["start_offset"]
        first = adapter.random_values(state, 3)["values"]
        adapter.rewind(state)
        self.assertEqual(adapter.info(state)["start_offset"], start)
        self.assertEqual(adapter.random_values(state, 3)["values"], first)
        for invalid in (-1, 2049, 1.5):
            with self.assertRaises(ValueError):
                adapter.random_values(state, invalid)
        with self.assertRaises(ValueError):
            adapter.sample(state, len(adapter.SAMPLE))
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "empty"
            path.touch()
            with self.assertRaises(ValueError):
                adapter.load(state, path)

    def test_genome_limit(self):
        from unittest.mock import patch
        from forbantearny.playground import genetics_adapter, randomness_adapter
        self.assertEqual(adapter.MAX_GENOME, 256 * 1024 * 1024)
        self.assertEqual(genetics_adapter.LIMIT, adapter.MAX_GENOME)
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "strand.bin"
            with patch.object(adapter, "MAX_GENOME", 4):
                path.write_bytes(b"abcd")
                self.assertEqual(adapter.read_genome(path), b"abcd")
                path.write_bytes(b"abcde")
                for load in (adapter.read_genome,
                             lambda p: randomness_adapter.load(randomness_adapter.create(), p),
                             lambda p: genetics_adapter.load(genetics_adapter.create(), "a", p)):
                    with self.assertRaises(ValueError):
                        load(path)

    def test_registry_instances(self):
        session = {}
        new_instance(session, "keflex", "first")
        new_instance(session, "keflex", "second")
        initial = invoke(session, "second", "info", [])
        invoke(session, "first", "ingest", ["a different thought"])
        self.assertEqual(invoke(session, "second", "info", []), initial)


if __name__ == "__main__":
    unittest.main()
