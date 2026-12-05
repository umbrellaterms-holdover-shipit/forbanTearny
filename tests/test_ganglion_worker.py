"""Offline regression tests; Keras tests skip when unavailable."""
import importlib.util
from pathlib import Path
import pytest
import numpy as np

path = Path(__file__).resolve().parents[1] / "apps" / "ganglion" / "worker.py"
spec = importlib.util.spec_from_file_location("ganglion_worker", path)
worker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(worker)

def test_wire():
    x = np.array([0.5, -1.0, 3.0], dtype=np.float32)
    np.testing.assert_array_equal(worker.decode(worker.encode(x)), x)
    with pytest.raises(ValueError):
        worker.decode(worker.encode([float("nan")]))

def test_dense_retains_weights():
    pytest.importorskip("torch")
    pytest.importorskip("keras")
    layers = {}
    x = np.array([1, 2, 3], dtype=np.float32)
    a = worker.evaluate(layers, "a", "Dense", 4, "tanh", x)
    b = worker.evaluate(layers, "a", "Dense", 4, "tanh", x)
    assert a.shape == (1, 4)
    np.testing.assert_array_equal(a, b)
    assert worker.evaluate(layers, "b", "Conv1D", 2, "linear", x).shape == (1, 3, 2)
