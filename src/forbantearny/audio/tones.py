"""Stereo sine blocks and seamless integer-cycle loops, extracted from Gensound."""
import numpy as np

from .pcm import positive_int, as_samples


def stereo_tone(frames, sample_rate, frequencies, phase=(0., 0.)):
    """Return frame-major stereo samples and phase for the next block."""
    frames = positive_int(frames, 'frames')
    rate = positive_int(sample_rate, 'sample_rate')
    frequencies = np.asarray(frequencies, dtype=float)
    phase = np.asarray(phase, dtype=float)
    if frequencies.shape != (2,) or phase.shape != (2,):
        raise ValueError('expected two frequencies and phases')
    if not np.isfinite(frequencies).all() or not np.isfinite(phase).all():
        raise ValueError('frequencies and phases must be finite')
    step = 2 * np.pi * frequencies / rate
    samples = np.sin(np.arange(frames)[:, None] * step + phase)
    return as_samples(samples), (phase + frames * step) % (2 * np.pi)


def loop_tone(frames, sample_rate, frequencies):
    """Quantize frequencies to whole cycles per loop to avoid phase jumps."""
    frames = positive_int(frames, 'frames')
    rate = positive_int(sample_rate, 'sample_rate')
    adjusted = np.rint(np.asarray(frequencies, dtype=float) * frames / rate) * rate / frames
    return stereo_tone(frames, rate, adjusted)[0]


def pan_stereo(samples, balance):
    """Apply constant-power left/right gain without mutating input."""
    samples = as_samples(samples)
    if samples.ndim != 2 or samples.shape[1] != 2 or not 0 <= balance <= 1:
        raise ValueError('expected stereo and balance in [0, 1]')
    angle = balance * np.pi / 2
    return as_samples(samples * [np.cos(angle), np.sin(angle)])


def mix_tones(frames, sample_rate, targets, previous=None):
    """Mix ID-keyed (frequency, balance, amplitude) targets with per-block ramps.

    Return (stereo samples, next state). Removed IDs fade out for one block.
    New IDs start at zero amplitude; frequency changes preserve oscillator phase.
    The caller owns both targets and state; neither is mutated.
    """
    frames = positive_int(frames, 'frames')
    rate = positive_int(sample_rate, 'sample_rate')
    previous = {} if previous is None else previous
    output = np.zeros((frames, 2), dtype=np.float64)
    state = {}
    for key in dict.fromkeys((*previous, *targets)):
        if key in targets:
            frequency, balance, amplitude = map(float, targets[key])
            if not np.isfinite([frequency, balance, amplitude]).all() or not (0 <= frequency <= rate / 2 and 0 <= balance <= 1 and 0 <= amplitude <= 1):
                raise ValueError(f'invalid oscillator target: {key}')
        else:
            frequency, balance, _, _ = previous[key]
            amplitude = 0.
        _, old_balance, old_amp, phase = previous.get(key, (frequency, balance, 0., 0.))
        raw, end = stereo_tone(frames, rate, (frequency, frequency), (phase, phase))
        # Include the previous endpoint except for a one-frame block, where the
        # new target is the only sample available.
        progress = np.linspace(0., 1., frames) if frames > 1 else np.ones(1)
        amps = old_amp + progress * (amplitude - old_amp)
        angle = (old_balance + progress * (balance - old_balance)) * np.pi / 2
        output += raw * np.column_stack((np.cos(angle) * amps, np.sin(angle) * amps))
        if key in targets:
            state[key] = (frequency, balance, amplitude, float(end[0]))
    return as_samples(output), state
