"""Array-only RMS and periodicity, inspired by Pitchbench and controller1."""
import math

import numpy as np

from .pcm import as_samples, positive_int, to_mono


def rms(samples):
    """Root mean square across all frames/channels; empty audio returns zero."""
    arr = as_samples(samples)
    return float(np.sqrt(np.mean(arr.astype(np.float64) ** 2))) if arr.size else 0.0


def estimate_pitch(samples, sample_rate, min_hz=65., max_hz=600.,
                   silence_rms=0.005, min_confidence=0.75):
    """Return (Hz or None, normalized autocorrelation confidence in [0, 1]).

    Average channels, remove DC, and select the earliest strong local maximum
    within the lag range. Needs at least two periods of the candidate; confidence
    measures periodicity, not a calibrated probability of voiced speech.
    """
    rate = positive_int(sample_rate, 'sample_rate')
    if not all(map(math.isfinite, (min_hz, max_hz, silence_rms, min_confidence))) or not (
        0 < min_hz < max_hz < rate / 2 and silence_rms >= 0 and 0 < min_confidence <= 1
    ):
        raise ValueError('invalid pitch bounds or thresholds')
    mono, _ = to_mono(samples, rate)
    n = len(mono)
    lo = max(2, math.floor(rate / max_hz))
    hi = min(math.ceil(rate / min_hz), n // 2)
    if hi < lo:
        return None, 0.0
    x = mono.astype(np.float64)
    x -= x.mean()
    if rms(x) <= silence_rms:
        return None, 0.0
    # FFT autocorrelation avoids quadratic work on microphone windows.
    size = 1 << (2 * n - 1).bit_length()
    spec = np.fft.rfft(x, n=size)
    corr = np.fft.irfft(spec * spec.conj(), n=size)[:hi + 2]
    energy = np.r_[0., np.cumsum(x * x)]
    lags = np.arange(len(corr))
    denom = np.sqrt(np.maximum(0., energy[n - lags] * (energy[n] - energy[lags])))
    corr = np.divide(corr, denom, out=np.zeros_like(corr), where=denom > 0)
    peaks = [i for i in range(lo, hi + 1) if corr[i] >= corr[i-1] and corr[i] > corr[i+1]]
    if not peaks:
        return None, 0.0
    best = max(0., min(1., float(max(corr[i] for i in peaks))))
    if best < min_confidence:
        return None, best
    lag = next(i for i in peaks if corr[i] >= max(min_confidence, best * .92))
    left, middle, right = corr[lag-1:lag+2]
    curvature = left - 2 * middle + right
    offset = float(np.clip(.5 * (left - right) / curvature, -.5, .5)) if curvature else 0.
    hz = rate / (lag + offset)
    confidence = float(np.clip(middle, 0., 1.))
    return (hz if min_hz <= hz <= max_hz else None), confidence
