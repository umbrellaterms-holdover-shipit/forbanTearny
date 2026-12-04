"""Sweep two independent oscillators across stereo and optionally export a phase-aligned excerpt."""
from fractions import Fraction
from math import ceil, lcm

import numpy as np
from forbantearny.audio import stereo_tone, play_chunks, write_wav

# Gensound 3: (12 seconds, dump enabled, no minimum export duration).
# Gensound 4: (6 seconds, dump disabled, minimum export duration 8 seconds).
SECONDS, DUMP, MIN_DUMP_SECONDS = 12, True, 0
SAMPLE_RATE = 44100
CHUNK = 1024
FREQUENCIES = (400., 404.)
SWEEP_STEP = .1


def phase_period(rate, frequencies):
    """Exact common period in samples for constant decimal frequencies."""
    return lcm(*( (Fraction(str(f)) / rate).denominator for f in frequencies))


def blocks(seconds, rate, frequencies, chunk, step=SWEEP_STEP):
    phase = (0., 0.)
    total = round(seconds * rate)
    interval = max(1, round(step * rate))
    for start in range(0, total, chunk):
        size = min(chunk, total - start)
        raw, phase = stereo_tone(size, rate, frequencies, phase)
        # Match the original stepped, opposite pan sweeps, on the sample clock.
        frames = np.arange(start, start + size)
        progress = np.clip((frames // interval - 1) * interval / total, 0, 1)
        progress[frames < interval] = .5
        angle = progress * np.pi / 2
        left = raw[:, 0] * np.cos(angle) + raw[:, 1] * np.sin(angle)
        right = raw[:, 0] * np.sin(angle) + raw[:, 1] * np.cos(angle)
        yield np.column_stack((left, right)).astype(np.float32)


def excerpt(chunks, period, rate, minimum_seconds):
    """Export one recorded phase period after the first lock, tiled if requested."""
    if sum(len(block) for block in chunks) < 2 * period:
        return None
    segment = np.concatenate(chunks)[period:2 * period]
    peak = np.max(np.abs(segment))
    if peak:
        segment = segment * (.95 / peak)
    repeats = max(1, ceil(minimum_seconds * rate / period))
    return np.tile(segment, (repeats, 1))


def main():
    period = phase_period(SAMPLE_RATE, FREQUENCIES)
    captured = []
    count = 0

    def stream():
        nonlocal count
        for block in blocks(SECONDS, SAMPLE_RATE, FREQUENCIES, CHUNK):
            if DUMP and count < 2 * period:
                captured.append(block[:2 * period - count].copy())
            count += len(block)
            yield block

    try:
        play_chunks(stream(), SAMPLE_RATE)
    except KeyboardInterrupt:
        pass
    if DUMP:
        audio = excerpt(captured, period, SAMPLE_RATE, MIN_DUMP_SECONDS)
        if audio is None:
            print('Stopped before two complete oscillator periods; no file saved.')
        else:
            filename = f'phase_loop_{FREQUENCIES[0]:g}Hz_{FREQUENCIES[1]:g}Hz.wav'
            write_wav(filename, audio, SAMPLE_RATE)
            print(f'Saved {filename}: {len(audio) / SAMPLE_RATE:.3f}s. Pan changes may introduce a seam.')


if __name__ == '__main__':
    main()
