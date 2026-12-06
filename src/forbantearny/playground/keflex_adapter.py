"""Bounded playground adapter for the existing Python Keflex implementation."""
from hashlib import sha256
from pathlib import Path

MAX_GENOME = 1024 * 1024
MAX_TEXT = 8192
SAMPLE = b"Chop wood, carry water.\n" * 8


def _integer(value, low, high, label):
    if isinstance(value, bool) or not isinstance(value, (int, str)):
        raise ValueError(f"{label} must be an integer")
    number = int(value)
    if not low <= number <= high:
        raise ValueError(f"{label} must be in {low}..{high}")
    return number


def _install(state, data, source, offset):
    import numpy as np
    from waves.chaos.keflex import Keflex
    if not 1 <= len(data) <= MAX_GENOME:
        raise ValueError("Genome must contain 1 to 1048576 bytes")
    clock = offset == "clock"
    start = None if clock else _integer(offset, 0, len(data) - 1, "offset")
    generator = Keflex(np.frombuffer(data, dtype=np.uint8).copy(),
                       offset_by_clock=clock, name=source)
    if start is not None:
        generator.setstate((start, 0, 0))
    state.update(original=data, source=source, start=generator.getstate()[0],
                 generator=generator, mode="clock" if clock else "fixed",
                 ingestions=0, consumed_bits=0)
    return info(state)


def create():
    state = {}
    sample(state)
    return state


def sample(state, offset=0):
    return _install(state, SAMPLE, "built-in text", offset)


def load(state, path, offset=0):
    with Path(path).expanduser().open("rb") as stream:
        data = stream.read(MAX_GENOME + 1)
    return _install(state, data, Path(path).name, offset)


def rewind(state):
    start, source, original, mode = (state[k] for k in ("start", "source", "original", "mode"))
    _install(state, original, source, start)
    state["mode"] = mode
    return info(state)


def info(state):
    import numpy as np
    generator = state["generator"]
    data = generator.array.ravel().astype(np.uint8, copy=False)
    pointer, buffer, bits = generator.getstate()
    counts = np.bincount(data, minlength=256).reshape(16, 16).sum(axis=1)
    return {"source": state["source"], "bytes": int(data.size),
            "original_bytes": len(state["original"]), "offset_mode": state["mode"],
            "start_offset": int(state["start"]), "next_byte": int(pointer),
            "buffered_bits": int(bits), "bit_buffer": hex(int(buffer)),
            "consumed_bits": state["consumed_bits"], "ingestions": state["ingestions"],
            "sha256": sha256(data.tobytes()).hexdigest(),
            "prefix": data[:64].tobytes().hex(" "), "byte_bins": counts.tolist()}


def ingest(state, text):
    if not isinstance(text, str) or len(text.encode("utf-8")) > MAX_TEXT:
        raise ValueError("Ingestion requires text of at most 8192 UTF-8 bytes")
    # Keflex's original ingest uses pickle serialization, rotates and XORs.
    # Never deserialize input and never clear its existing bit buffer.
    state["generator"].ingest(text)
    state["ingestions"] += 1
    return info(state)


def random_values(state, count=128):
    count = _integer(count, 1, 2048, "count")
    values = [state["generator"].random() for _ in range(count)]
    state["consumed_bits"] += 53 * count
    bins = [0] * 20
    for value in values:
        bins[min(19, int(value * 20))] += 1
    return {"values": values, "bins": bins, "state": info(state)}


def bits(state, count=8):
    count = _integer(count, 1, 256, "bit count")
    result = state["generator"].getrandbits(count)
    state["consumed_bits"] += count
    return {"hex": hex(result), "binary": format(result, f"0{count}b"), "state": info(state)}
