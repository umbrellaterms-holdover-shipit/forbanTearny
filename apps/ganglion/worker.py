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
# Small sequential CPU layers rarely benefit from a large native thread pool.
CPU_THREADS = max(1, min(8, int(os.environ.get("GANGLION_CPU_THREADS", "2"))))
os.environ.setdefault("OMP_NUM_THREADS", str(CPU_THREADS))
os.environ.setdefault("MKL_NUM_THREADS", str(CPU_THREADS))
_runtime_ready = False

def inference_context():
    global _runtime_ready
    if os.environ.get("KERAS_BACKEND") != "torch":
        return contextlib.nullcontext()
    import torch
    if not _runtime_ready:
        torch.set_num_threads(CPU_THREADS)
        try:
            torch.set_num_interop_threads(1)
        except RuntimeError:
            pass  # Already initialized by an embedding caller.
        _runtime_ready = True
    return torch.no_grad()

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

def forward(layer, values, kind, activation):
    """Fast linear inference with Keras-owned parameters; no weight copies or autograd."""
    import keras
    import numpy as np
    with inference_context():
        if (os.environ.get("KERAS_BACKEND") == "torch"
                and kind in ("Dense", "Conv1D") and activation == "linear"):
            import torch
            import torch.nn.functional as F
            if not layer.built:
                layer.build(values.shape)
            x = torch.from_numpy(np.asarray(values, dtype=np.float32))
            kernel = layer.kernel.value
            bias = layer.bias.value if layer.use_bias else None
            if kind == "Dense":
                out = F.linear(x, kernel.transpose(0, 1), bias)
            else:
                out = F.conv1d(x.transpose(1, 2), kernel.permute(2, 1, 0), bias, padding=1).transpose(1, 2)
            return out.detach().numpy()
        return keras.ops.convert_to_numpy(layer(values, training=False))

def evaluate(layers, node_id, kind, units, activation, values, shaped=False):
    import keras
    import numpy as np
    if not 1 <= units <= 1024:
        raise ValueError("units must be 1..1024")
    if activation not in ("linear", "relu", "tanh", "sigmoid", "softmax"):
        raise ValueError("unsupported activation")
    if shaped:
        if kind in ("Conv1D", "GRU"):
            if values.ndim == 1:
                values = values[:, None]
            if values.ndim != 2:
                raise ValueError(f"{kind} needs [time, channels], got {values.shape}")
        elif values.ndim < 1:
            raise ValueError("Expected a non-scalar tensor")
        shape = (1,) + values.shape
    else:
        shape = (1, -1, 1) if kind in ("Conv1D", "GRU") else (1, -1)
    channels = values.shape[-1] if shaped else (1 if kind in ("Conv1D", "GRU") else values.size)
    steps = values.shape[0] if shaped else values.size
    predicted = steps * units if kind == "Conv1D" else (values.size // channels * units if kind == "Dense" else units if kind == "GRU" else values.size)
    if predicted > 262144:
        raise ValueError(f"{kind}: input {values.shape}, predicted {predicted:,} output values, limit 262,144. Reduce time steps or units.")
    weights = (channels + 1) * units if kind == "Dense" else (3 * channels + 1) * units if kind == "Conv1D" else 3 * units * (channels + units + 2) if kind == "GRU" else 0
    if weights > 4000000:
        raise ValueError(f"{kind}: {channels} input channels, {units} units, {weights:,} weights exceed limit 4,000,000. Reduce channels or units.")
    key = (kind, units, activation, channels if kind != "Activation" else None)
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
    out = forward(layer, values.reshape(shape), kind, activation)
    if not np.isfinite(out).all():
        raise ValueError("nonfinite output")
    layers[node_id] = (key, layer)
    return out

def weight_sample(layer, count=128):
    import numpy as np
    weights = layer.get_weights()
    total = sum(x.size for x in weights)
    if not total:
        raise ValueError("Layer has no trainable parameters")
    count = min(count, total)
    start = int(np.random.randint(0, total - count + 1))
    pieces = []
    offset = 0
    for arr in weights:
        lo, hi = max(start, offset), min(start + count, offset + arr.size)
        if lo < hi:
            pieces.append(arr.reshape(-1)[lo-offset:hi-offset])
        offset += arr.size
    return start, np.concatenate(pieces)

def perturbed(weights, start, delta):
    import numpy as np
    if start < 0 or not 1 <= delta.size <= 128:
        raise ValueError("Invalid mutation block")
    result = [x.copy() for x in weights]
    if start + delta.size > sum(arr.size for arr in result):
        raise ValueError("Mutation outside parameter range")
    offset = 0
    for arr in result:
        lo, hi = max(start, offset), min(start + delta.size, offset + arr.size)
        if lo < hi:
            arr.reshape(-1)[lo-offset:hi-offset] += delta[lo-start:hi-start]
        if not np.isfinite(arr).all():
            raise ValueError("Mutation produced nonfinite weights")
        offset += arr.size
    return result

def trial(layer, kind, start, delta, values):
    import keras
    import numpy as np
    old = layer.get_weights()
    candidate = perturbed(old, start, delta)
    if kind == "Conv1D" and values.ndim == 1:
        values = values[:, None]
    try:
        layer.set_weights(candidate)
        out = forward(layer, values[None, ...], kind, layer.activation.__name__)[0]
        if not np.isfinite(out).all():
            raise ValueError("Trial output is nonfinite")
        return out
    finally:
        layer.set_weights(old)

def wire_tensor(result):
    return ",".join(map(str, result.shape)) + "\t" + encode(result)

def checkpoint_model(key, layer=None):
    """Use Keras native weight serialization, with an explicit supported layer type."""
    import keras
    kind, units, activation, channels = key
    if kind not in ("Dense", "Conv1D", "GRU") or not 1 <= units <= 1024 or not 1 <= channels <= 262144:
        raise ValueError("Unsupported checkpoint layer configuration")
    if activation not in ("linear", "relu", "tanh", "sigmoid", "softmax"):
        raise ValueError("Invalid checkpoint activation")
    count = (channels + 1) * units if kind == "Dense" else (3 * channels + 1) * units if kind == "Conv1D" else 3 * units * (channels + units + 2)
    if count > 4000000:
        raise ValueError("Checkpoint exceeds parameter budget")
    if layer is None:
        if kind == "Dense":
            layer = keras.layers.Dense(units, activation=activation)
        elif kind == "Conv1D":
            layer = keras.layers.Conv1D(units, 3, padding="same", activation=activation)
        else:
            layer = keras.layers.GRU(units, activation=activation)
    shape = (channels,) if kind == "Dense" else (None, channels)
    model = keras.Sequential([keras.Input(shape=shape), layer])
    return model, layer

def save_layer(layers, node_id, path):
    if node_id not in layers:
        return "NONE"
    key, layer = layers[node_id]
    model, _ = checkpoint_model(key, layer)
    model.save_weights(path)
    return ",".join(map(str, key))

def load_layer(layers, node_id, metadata, path):
    import numpy as np
    kind, units, activation, channels = metadata.split(",")
    key = (kind, int(units), activation, int(channels))
    model, layer = checkpoint_model(key)
    model.load_weights(path)
    if not all(np.isfinite(w).all() for w in layer.get_weights()):
        raise ValueError("Checkpoint contains nonfinite weights")
    layers[node_id] = (key, layer)

def checkpoint_path(payload):
    return base64.b64decode(payload, validate=True).decode("utf-8")

def handle(line, layers):
    parts = line.rstrip("\r\n").split("\t")
    cmd = parts[0]
    if cmd == "EXPORT_LINEAR" and len(parts) == 3:
        import numpy as np
        if parts[1] not in layers:
            return "NONE"
        key, layer = layers[parts[1]]
        if key[0] not in ("Dense", "Conv1D") or key[2] != "linear":
            raise ValueError("Not a linear layer")
        with open(checkpoint_path(parts[2]), "wb") as stream:
            for weight in layer.get_weights():
                stream.write(np.asarray(weight, dtype="<f4").tobytes())
        return ",".join(map(str, key))
    if cmd == "IMPORT_LINEAR" and len(parts) == 4:
        import numpy as np
        kind, units, activation, channels = parts[2].split(",")
        key = (kind, int(units), activation, int(channels))
        if kind not in ("Dense", "Conv1D") or activation != "linear":
            raise ValueError("Not a linear layer")
        _, layer = checkpoint_model(key)
        existing = layer.get_weights()
        count = sum(weight.size for weight in existing)
        with open(checkpoint_path(parts[3]), "rb") as stream:
            raw = stream.read(count * 4 + 1)
        if len(raw) != count * 4:
            raise ValueError("Invalid linear weight length")
        flat = np.frombuffer(raw, dtype="<f4")
        if not np.isfinite(flat).all():
            raise ValueError("Nonfinite linear weights")
        offset = 0
        weights = []
        for weight in existing:
            weights.append(flat[offset:offset+weight.size].reshape(weight.shape).copy())
            offset += weight.size
        layer.set_weights(weights)
        layers[parts[1]] = (key, layer)
        return ""
    if cmd == "SAVE_LAYER" and len(parts) == 3:
        return save_layer(layers, parts[1], checkpoint_path(parts[2]))
    if cmd == "LOAD_LAYER" and len(parts) == 4:
        load_layer(layers, parts[1], parts[2], checkpoint_path(parts[3]))
        return ""
    if cmd == "CAPS":
        return "binary-tensors-v1"
    if cmd == "PING":
        import keras
        return "keras " + keras.__version__ + " / " + keras.backend.backend()
    if cmd == "RESET":
        layers.clear()
        return ""
    if cmd == "DROP":
        layers.pop(parts[1], None)
        return ""
    if cmd in ("SAMPLE", "TRIAL", "APPLY"):
        if len(parts) < 2 or parts[1] not in layers:
            raise ValueError("Learning requires an evaluated layer")
        key, layer = layers[parts[1]]
        if key[0] not in ("Dense", "Conv1D"):
            raise ValueError("Learning currently supports Dense and Conv1D")
        if cmd == "SAMPLE" and len(parts) == 2:
            start, values = weight_sample(layer)
            return str(start) + "\t" + encode(values)
        if cmd == "TRIAL" and len(parts) == 6:
            _, _, start, delta, dims, payload = parts
            shape = tuple(int(x) for x in dims.split(","))
            if not 1 <= len(shape) <= 4 or any(x <= 0 for x in shape):
                raise ValueError("Invalid trial shape")
            values = decode(payload).reshape(shape)
            return wire_tensor(trial(layer, key[0], int(start), decode(delta), values))
        if cmd == "APPLY" and len(parts) == 4:
            layer.set_weights(perturbed(layer.get_weights(), int(parts[2]), decode(parts[3])))
            return ""
        raise ValueError("Invalid learning request")
    if cmd == "EVAL2" and len(parts) == 7:
        _, node_id, kind, units, activation, shape_text, payload = parts
        shape = tuple(int(x) for x in shape_text.split(","))
        if not 1 <= len(shape) <= 4 or any(x <= 0 for x in shape):
            raise ValueError(f"Invalid tensor shape {shape}")
        values = decode(payload).reshape(shape)
        result = evaluate(layers, node_id, kind, int(units), activation, values, shaped=True)[0]
        return ",".join(map(str, result.shape)) + "\t" + encode(result)
    if cmd == "EVAL" and len(parts) == 6:
        _, node_id, kind, units, activation, payload = parts
        return encode(evaluate(layers, node_id, kind, int(units), activation, decode(payload)))
    raise ValueError("unknown request")

def binary_values(source, dims, length):
    import numpy as np
    size = int(length)
    if size < 4 or size > 1048576 or size % 4:
        raise ValueError("Invalid binary tensor length")
    raw = source.read(size)
    if len(raw) != size:
        raise EOFError("Truncated binary tensor")
    values = np.frombuffer(raw, dtype="<f4").copy()
    shape = tuple(int(x) for x in dims.split(","))
    if not 1 <= len(shape) <= 4 or any(x <= 0 for x in shape):
        raise ValueError("Invalid binary tensor shape")
    if not np.isfinite(values).all():
        raise ValueError("Nonfinite input")
    return values.reshape(shape)

def binary_handle(parts, source, layers):
    cmd = parts[0]
    if cmd == "EVAL3" and len(parts) == 7:
        _, node_id, kind, units, activation, dims, length = parts
        values = binary_values(source, dims, length)
        return evaluate(layers, node_id, kind, int(units), activation, values, shaped=True)[0]
    if cmd == "TRIAL3" and len(parts) == 6:
        _, node_id, start, delta, dims, length = parts
        values = binary_values(source, dims, length)
        key, layer = layers[node_id]
        if key[0] not in ("Dense", "Conv1D"):
            raise ValueError("Unsupported learning layer")
        return trial(layer, key[0], int(start), decode(delta), values)
    raise ValueError("Invalid binary request")

def binary_response(result):
    import numpy as np
    raw = np.asarray(result, dtype="<f4").tobytes()
    shape = ",".join(map(str, result.shape))
    return f"OKB\t{shape}\t{len(raw)}\n".encode("ascii"), raw

def main():
    layers = {}
    source, output = sys.stdin.buffer, sys.stdout.buffer
    while True:
        line = source.readline()
        if not line:
            break
        try:
            with contextlib.redirect_stdout(sys.stderr):
                line = line.decode("utf-8")
                parts = line.rstrip("\r\n").split("\t")
                if parts[0] in ("EVAL3", "TRIAL3"):
                    result = binary_handle(parts, source, layers)
                    header, raw = binary_response(result)
                    output.write(header)
                    output.write(raw)
                else:
                    result = handle(line, layers)
                    output.write(("OK\t" + result + "\n").encode("utf-8"))
        except Exception as exc:
            response = "ERR\t" + (type(exc).__name__ + ": " + str(exc)).replace("\n", " ").replace("\r", " ").replace("\t", " ")
            output.write((response + "\n").encode("utf-8"))
            if isinstance(exc, EOFError):
                output.flush()
                break
        output.flush()

if __name__ == "__main__":
    main()
