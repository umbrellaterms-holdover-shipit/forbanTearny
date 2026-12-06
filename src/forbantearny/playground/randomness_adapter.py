"""Compare finite samples of actual Keflex and seeded Python random streams."""
from pathlib import Path
from math import sqrt
import random
from .keflex_adapter import MAX_GENOME, SAMPLE, _integer


def create():
    return {"data": SAMPLE, "source": "built-in text"}


def info(state):
    return {"source": state["source"], "bytes": len(state["data"])}


def load(state, path):
    with Path(path).expanduser().open("rb") as stream:
        data = stream.read(MAX_GENOME + 1)
    if not 1 <= len(data) <= MAX_GENOME:
        raise ValueError("Genome must contain 1..1048576 bytes")
    state.update(data=data, source=Path(path).name)
    return info(state)


def sample(state, kind="text"):
    samples = {"text": SAMPLE, "zero": bytes(256), "ramp": bytes(range(256)),
               "alternating": bytes([0xAA, 0x55]) * 128}
    if kind not in samples:
        raise ValueError("Sample must be text, zero, ramp or alternating")
    state.update(data=samples[kind], source="sample: " + kind)
    return info(state)


def summarize(values, bins):
    n = len(values)
    mean = sum(values) / n
    variance = sum((v - mean) ** 2 for v in values) / n
    counts = [0] * bins
    for v in values:
        counts[min(bins - 1, int(v * bins))] += 1
    a, b = values[:-1], values[1:]
    ma, mb = sum(a) / len(a), sum(b) / len(b)
    aa = sum((x - ma) ** 2 for x in a)
    bb = sum((y - mb) ** 2 for y in b)
    correlation = (sum((x - ma) * (y - mb) for x, y in zip(a, b)) /
                   sqrt(aa * bb)) if aa and bb else None
    return {"values": values, "histogram": counts, "mean": mean,
            "stddev": sqrt(variance), "lag1": correlation,
            "unique": len(set(values)), "minimum": min(values), "maximum": max(values)}


def compare(state, count=1024, bins=32, seed=0, offset=0, text=""):
    import numpy as np
    from waves.chaos.keflex import Keflex
    count = _integer(count, 2, 4096, "count")
    bins = _integer(bins, 4, 128, "bins")
    seed = _integer(seed, 0, 2147483647, "seed")
    offset = _integer(offset, 0, len(state["data"]) - 1, "offset")
    if not isinstance(text, str) or len(text.encode("utf-8")) > 8192:
        raise ValueError("Ingestion text must be at most 8192 UTF-8 bytes")
    k = Keflex(np.frombuffer(state["data"], dtype=np.uint8).copy(), offset_by_clock=False)
    k.setstate((offset, 0, 0))
    if text:
        k.ingest(text)
    mt = random.Random(seed)
    # Fixed work per draw. Rejection-based randint can fail to terminate
    # on some periodic Keflex streams; no hidden resampling in this toy.
    left = summarize([k.random() for _ in range(count)], bins)
    right = summarize([mt.random() for _ in range(count)], bins)
    return {"keflex": left, "standard": right, "count": count, "bins": bins,
            "seed": seed, "offset": offset, "ingested": bool(text), **info(state)}
