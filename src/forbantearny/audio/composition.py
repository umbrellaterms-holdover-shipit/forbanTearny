"""Independent recorded-audio composition, based on Keratinstitch's crossfade."""
import math
import numpy as np

from .pcm import as_samples, positive_int


def crossfade(samples, sample_rate, other, other_rate, overlap_ms=15.):
    """Equal-power concatenation; clamp overlap to the shorter clip.

    Rates and channel counts must match; no implicit conversion or clipping.
    A one-frame overlap uses equal gains. Empty clips are allowed.
    """
    rate = positive_int(sample_rate, 'sample_rate')
    if rate != positive_int(other_rate, 'other_rate'):
        raise ValueError('sample rates must match')
    if not math.isfinite(overlap_ms) or overlap_ms < 0:
        raise ValueError('overlap_ms must be finite and nonnegative')
    a, b = as_samples(samples), as_samples(other)
    channels = lambda x: 1 if x.ndim == 1 else x.shape[1]
    if channels(a) != channels(b):
        raise ValueError('channel counts must match')
    if channels(a) == 1:
        a, b = a.reshape(-1), b.reshape(-1)
    count = min(len(a), len(b), round(min(overlap_ms, 1000 * min(len(a), len(b)) / rate) * rate / 1000))
    if not count:
        return as_samples(np.concatenate((a, b))), rate
    angle = np.linspace(0., np.pi / 2, count) if count > 1 else np.array([np.pi / 4])
    if a.ndim == 2:
        angle = angle[:, None]
    blend = a[-count:] * np.cos(angle) + b[:count] * np.sin(angle)
    return as_samples(np.concatenate((a[:-count], blend, b[count:]))), rate
