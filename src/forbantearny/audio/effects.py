"""Small array-only transformations. Speed semantics correct the legacy pipeline."""
import math
from fractions import Fraction

from .pcm import as_samples, positive_int, resample


def shift_speed(samples, sample_rate, factor=1.):
    """Change pitch and duration together: factor 2 is twice as fast/high.

    Keep the declared playback rate; use bounded rational polyphase resampling.
    The factor range [0.25, 4] and denominator limit bound filter cost.
    """
    rate = positive_int(sample_rate, 'sample_rate')
    arr = as_samples(samples)
    if not math.isfinite(factor) or not .25 <= factor <= 4:
        raise ValueError('speed factor must be in [0.25, 4]')
    ratio = Fraction(1 / factor).limit_denominator(128)
    out, _ = resample(arr, ratio.denominator, ratio.numerator)
    return out, rate
