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

def test_stacked_conv_preserves_channels():
    pytest.importorskip("torch")
    pytest.importorskip("keras")
    layers = {}
    x = np.zeros(512, dtype=np.float32)
    a = worker.evaluate(layers, "a", "Conv1D", 32, "tanh", x, shaped=True)[0]
    b = worker.evaluate(layers, "b", "Conv1D", 64, "tanh", a, shaped=True)[0]
    assert a.shape == (512, 32)
    assert b.shape == (512, 64)
    reply = worker.handle("EVAL2\tc\tConv1D\t64\ttanh\t512,32\t" + worker.encode(a), layers)
    shape, payload = reply.split("\t")
    assert shape == "512,64"
    assert worker.decode(payload).size == 32768
    with pytest.raises(ValueError, match="predicted"):
        worker.evaluate(layers, "d", "Conv1D", 1024, "tanh", a, shaped=True)

def test_mutation_block_is_transactional():
    weights = [np.array([[1., 2.], [3., 4.]], dtype=np.float32),
               np.array([5., 6.], dtype=np.float32)]
    changed = worker.perturbed(weights, 3, np.array([.5, -.5], dtype=np.float32))
    np.testing.assert_array_equal(changed[0], [[1, 2], [3, 4.5]])
    np.testing.assert_array_equal(changed[1], [4.5, 6])
    np.testing.assert_array_equal(weights[0], [[1, 2], [3, 4]])

def test_trial_restores_and_apply_changes_weights():
    pytest.importorskip("torch")
    pytest.importorskip("keras")
    layers = {}
    x = np.array([1., 2.], dtype=np.float32)
    baseline = worker.evaluate(layers, "a", "Dense", 2, "linear", x, shaped=True)[0]
    sample = worker.handle("SAMPLE\ta", layers)
    start, encoded = sample.split("\t")
    delta = np.full(worker.decode(encoded).shape, .1, dtype=np.float32)
    payload = worker.encode(delta)
    response = worker.handle("TRIAL\ta\t" + start + "\t" + payload + "\t2\t" + worker.encode(x), layers)
    _, data = response.split("\t")
    candidate = worker.decode(data)
    assert not np.allclose(candidate, baseline)
    np.testing.assert_array_equal(worker.evaluate(layers, "a", "Dense", 2, "linear", x, shaped=True)[0], baseline)
    worker.handle("APPLY\ta\t" + start + "\t" + payload, layers)
    np.testing.assert_allclose(worker.evaluate(layers, "a", "Dense", 2, "linear", x, shaped=True)[0], candidate)

def test_keras_checkpoint_roundtrip(tmp_path):
    pytest.importorskip("torch")
    pytest.importorskip("keras")
    layers = {}
    x = np.array([1., 2., 3.], dtype=np.float32)
    for kind in ("Dense", "Conv1D", "GRU"):
        worker.evaluate(layers, "a", kind, 4, "tanh", x, shaped=True)
        layer = layers["a"][1]
        layer.set_weights([np.full_like(w, .125) for w in layer.get_weights()])
        expected = worker.evaluate(layers, "a", kind, 4, "tanh", x, shaped=True)
        path = str(tmp_path / (kind + ".weights.h5"))
        key = worker.save_layer(layers, "a", path)
        restored = {}
        worker.load_layer(restored, "new", key, path)
        np.testing.assert_array_equal(worker.evaluate(restored, "new", kind, 4, "tanh", x, shaped=True), expected)
