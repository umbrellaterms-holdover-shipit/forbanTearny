"""Persistent local Ganglion adapter. Run from the existing Python environment.
Protocol: tab-delimited requests; one OK/ERR response per request.
Tensor payloads are base64 little-endian float32 vectors. No installation.
"""
import base64
import contextlib
import os
import sys
from pathlib import Path

BACKEND = "torch"
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "src"))
os.environ.setdefault("KERAS_BACKEND", BACKEND)
os.environ.setdefault("CUDA_VISIBLE_DEVICES", "-1")

def encode(values):
    import numpy as np
    return base64.b64encode(np.asarray(values, dtype="<f4").reshape(-1).tobytes()).decode("ascii")

def decode(text):
    import numpy as np
    raw = base64.b64decode(text, validate=True)
    if len(raw) % 4 or len(raw) > 4 * 1024 * 1024:
        raise ValueError("invalid tensor payload")
    values = np.frombuffer(raw, dtype="<f4").copy()
    if not values.size or not np.isfinite(values).all():
        raise ValueError("empty or nonfinite input")
    return values

def evaluate(layers, node_id, kind, units, activation, values):
    import keras
    import numpy as np
    if not 1 <= units <= 1024:
        raise ValueError("units must be 1..1024")
    if activation not in ("linear", "relu", "tanh", "sigmoid", "softmax"):
        raise ValueError("unsupported activation")
    key = (kind, units, activation, values.size if kind == "Dense" else None)
    old = layers.get(node_id)
    if old is None or old[0] != key:
        if kind == "Dense":
            layer = keras.layers.Dense(units, activation=activation)
        elif kind == "Conv1D":
            layer = keras.layers.Conv1D(units, 3, padding="same", activation=activation)
        elif kind == "GRU":
            layer = keras.layers.GRU(units, activation=activation)
        elif kind == "Activation":
            layer = keras.layers.Activation(activation)
        else:
            raise ValueError("unsupported layer: " + kind)
        # Commit replacement only after a successful evaluation.
    else:
        layer = old[1]
    shape = (1, -1, 1) if kind in ("Conv1D", "GRU") else (1, -1)
    if kind == "Conv1D" and values.size * units > 262144:
        raise ValueError("convolution output exceeds budget")
    if kind == "Dense" and values.size * units > 4000000:
        raise ValueError("dense weights exceed budget")
    out = keras.ops.convert_to_numpy(layer(values.reshape(shape), training=False))
    if not np.isfinite(out).all():
        raise ValueError("nonfinite output")
    layers[node_id] = (key, layer)
    return out

def handle(line, layers):
    parts = line.rstrip("\r\n").split("\t")
    cmd = parts[0]
    if cmd == "PING":
        import keras
        return "keras " + keras.__version__ + " / " + keras.backend.backend()
    if cmd == "RESET":
        layers.clear()
        return ""
    if cmd == "DROP":
        layers.pop(parts[1], None)
        return ""
    if cmd == "EVAL" and len(parts) == 6:
        _, node_id, kind, units, activation, payload = parts
        return encode(evaluate(layers, node_id, kind, int(units), activation, decode(payload)))
    raise ValueError("unknown request")

def main():
    layers = {}
    output = sys.stdout
    for line in sys.stdin:
        try:
            with contextlib.redirect_stdout(sys.stderr):
                result = handle(line, layers)
            response = "OK\t" + result
        except Exception as exc:
            response = "ERR\t" + (type(exc).__name__ + ": " + str(exc)).replace("\n", " ").replace("\r", " ").replace("\t", " ")
        print(response, file=output, flush=True)

if __name__ == "__main__":
    main()
