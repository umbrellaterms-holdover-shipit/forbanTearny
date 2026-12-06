"""File crossover using the original gametes primitives; safe local experiments."""
from hashlib import sha256
from pathlib import Path
import random

from .keflex_adapter import MAX_GENOME as LIMIT, read_genome
SAMPLES = {"a": b"Chop wood, carry water.\n" * 8,
           "b": b"Grow roots, follow rivers.\n" * 8,
           "mask": bytes([0xAA, 0x55, 0xF0, 0x0F]) * 64}


def integer(value, low, high):
    if isinstance(value, bool) or not isinstance(value, (int, str)):
        raise ValueError("Expected integer")
    number = int(value)
    if not low <= number <= high:
        raise ValueError(f"Expected {low}..{high}")
    return number


def create():
    return {"strands": dict(SAMPLES), "names": {k: "sample " + k for k in SAMPLES},
            "child": None, "used_mask": None, "base": None, "parents": None,
            "recipe": None, "mutations": 0}


def clear_child(state):
    state.update(child=None, used_mask=None, base=None, parents=None, recipe=None, mutations=0)


def load(state, role, path):
    if role not in SAMPLES:
        raise ValueError("Role must be a, b or mask")
    data = read_genome(path)
    state["strands"][role] = data
    state["names"][role] = Path(path).name
    clear_child(state)
    return info(state)


def sample(state):
    state.clear()
    state.update(create())
    return info(state)


def info(state, offset=0):
    offset = integer(offset, 0, LIMIT)
    def summary(data, name):
        return {"name": name, "bytes": len(data), "sha256": sha256(data).hexdigest(),
                "preview": list(data[offset:offset + 64])}
    result = {role: summary(data, state["names"][role]) for role, data in state["strands"].items()}
    result.update(offset=offset, child=None, used_mask=None, parents=None,
                  recipe=state["recipe"], mutations=state["mutations"])
    if state["child"] is not None:
        child, mask = state["child"], state["used_mask"]
        import numpy as np
        lookup = np.array([v.bit_count() for v in range(256)], dtype=np.uint8)
        a = np.frombuffer(mask, dtype=np.uint8)
        b = np.frombuffer(child, dtype=np.uint8)
        c = np.frombuffer(state["base"], dtype=np.uint8)
        count_a = changed = 0
        for start in range(0, len(mask), 1024 * 1024):
            stop = start + 1024 * 1024
            count_a += int(lookup[a[start:stop]].sum())
            changed += int(lookup[b[start:stop] ^ c[start:stop]].sum())
        result.update(child=summary(child, "offspring"),
                      used_mask=summary(mask, "applied mask"),
                      parents=[summary(data, "padded " + role) for data, role in zip(state["parents"], ("a", "b"))],
                      a_bits=count_a, total_bits=len(mask)*8,
                      changed_bits=changed)
    return result


def breed(state, mode="file", seed=0, share=50):
    from waves.chaos import gametes
    import numpy as np
    seed = integer(seed, 0, 2147483647)
    share = integer(share, 0, 100)
    if mode not in ("file", "random"):
        raise ValueError("Mask mode must be file or random")
    a, b, mask = (state["strands"][k] for k in ("a", "b", "mask"))
    size = max(len(a), len(b), len(mask) if mode == "file" else 0)
    a = gametes.load_bytes_as_genome_strand(a, size)
    b = gametes.load_bytes_as_genome_strand(b, size)
    if mode == "file":
        mask = gametes.load_bytes_as_genome_strand(mask, size)
    else:
        # Seeded mask generation is playground policy; crossover itself is original.
        rng = np.random.default_rng(seed)
        if share == 0 or share == 100:
            mask = np.full(size, 255 if share == 100 else 0, dtype=np.uint8)
        else:
            mask = np.zeros(size, dtype=np.uint8)
            for bit in range(8):
                for start in range(0, size, 1024 * 1024):
                    end = min(size, start + 1024 * 1024)
                    mask[start:end] |= (rng.random(end - start) < share / 100).astype(np.uint8) << bit
    child = gametes.combine_gamete(a, b, mask).tobytes()
    state.update(child=child, base=child, used_mask=mask.tobytes(),
                 parents=(a.tobytes(), b.tobytes()), recipe={"mode": mode, "seed": seed, "share": share},
                 mutations=0)
    return info(state)


def mutate(state, count=1, seed=0):
    if state["child"] is None:
        raise ValueError("Breed an offspring first")
    count = integer(count, 1, min(65536, len(state["child"])*8))
    seed = integer(seed, 0, 2147483647)
    child = bytearray(state["child"])
    # New, explicit toy mutation policy; do not run legacy executable/culling scripts.
    for position in random.Random(seed).sample(range(len(child)*8), count):
        child[position//8] ^= 1 << (position % 8)
    state["child"] = bytes(child)
    state["mutations"] += 1
    return info(state)


def save(state, path):
    if state["child"] is None:
        raise ValueError("Breed an offspring first")
    target = Path(path).expanduser()
    if target.suffix.lower() != ".bin":
        raise ValueError("Save offspring with a .bin extension; never execute it")
    # Exclusive creation: never overwrite parents or prior offspring.
    with target.open("xb") as stream:
        stream.write(state["child"])
    return {"saved": str(target), "bytes": len(state["child"])}
