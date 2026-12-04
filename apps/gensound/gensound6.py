"""Live oscillator mixer controlled by an external JSON file."""
import json
from pathlib import Path
import time

import numpy as np
from forbantearny.audio import mix_tones, play_chunks, write_wav
from forbantearny.config import resource_path

SAMPLE_RATE = 44100
CHUNK = 1024
POLL_SECONDS = .1
CONFIG_FILE = None  # Default: configured runtime directory / oscillators.json
DUMP = False
OUTPUT = 'external_controlled_session.wav'


def read_targets(path, rate):
    """Return a complete snapshot or None if a write is in progress/invalid."""
    lock = path.with_name(path.name + '.lock')
    if lock.exists():
        return None
    try:
        before = path.stat()
        rows = json.loads(path.read_text(encoding='utf-8'))
        after = path.stat()
        if lock.exists() or (before.st_mtime_ns, before.st_size) != (after.st_mtime_ns, after.st_size):
            return None
        if not isinstance(rows, list):
            return None
        targets = {}
        for row in rows:
            key = row['id']
            if not isinstance(key, str) or not key or key in targets:
                return None
            f, b, a = (float(row[name]) for name in ('frequency', 'balance', 'amplitude'))
            if not np.isfinite([f, b, a]).all() or not (0 <= f <= rate / 2 and 0 <= b <= 1 and 0 <= a <= 1):
                return None
            targets[key] = (f, b, a)
        return targets
    except (OSError, ValueError, TypeError, KeyError, OverflowError):
        return None


def blocks(path, rate=SAMPLE_RATE, chunk=CHUNK):
    targets, state = {}, {}
    next_poll = 0.
    while True:
        now = time.monotonic()
        if now >= next_poll:
            update = read_targets(path, rate)
            if update is not None:
                targets = update
            next_poll = now + POLL_SECONDS
        block, state = mix_tones(chunk, rate, targets, state)
        yield block


def main():
    path = Path(CONFIG_FILE) if CONFIG_FILE is not None else resource_path('runtime') / 'oscillators.json'
    recorded = []
    print(f'Mixer running. Edit {path} or run controller1.py. Ctrl+C stops.')

    def stream():
        for block in blocks(path, SAMPLE_RATE, CHUNK):
            if DUMP:
                recorded.append(block)
            yield block

    try:
        play_chunks(stream(), SAMPLE_RATE)
    except KeyboardInterrupt:
        pass
    if recorded:
        write_wav(OUTPUT, np.concatenate(recorded), SAMPLE_RATE)
        print(f'Saved generated session: {OUTPUT} (not a seamless loop)')


if __name__ == '__main__':
    main()
