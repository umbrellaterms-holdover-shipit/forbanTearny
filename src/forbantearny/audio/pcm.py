"""Normalized floating-point audio and little-endian PCM16 WAV utilities.

Derived from bell_lab/audio.py's PCM export and waves/sound/pipeline.py's WAV
handling. The legacy modules are unchanged. Arrays are frame-major.
"""
import io
import operator
from pathlib import Path
import wave

import numpy as np


def positive_int(value, name):
    if isinstance(value, (bool, np.bool_)):
        raise ValueError(f'{name} must be a positive integer')
    try:
        value = operator.index(value)
    except TypeError as exc:
        raise ValueError(f'{name} must be a positive integer') from exc
    if value <= 0:
        raise ValueError(f'{name} must be a positive integer')
    return value


def as_samples(samples):
    """Convert finite real floats to float32; shape (frames,) or (frames, channels).

    Integer PCM must be decoded explicitly with from_pcm16. Values outside the
    nominal [-1, 1] range are allowed during processing, not clipped here.
    """
    arr = np.asarray(samples)
    if arr.dtype.kind != 'f':
        raise ValueError('audio samples must be floating point; decode integer PCM first')
    if arr.ndim not in (1, 2) or (arr.ndim == 2 and arr.shape[1] == 0):
        raise ValueError('expected (frames,) or (frames, channels)')
    with np.errstate(over='ignore'):
        arr = arr.astype(np.float32, copy=False)
    if not np.isfinite(arr).all():
        raise ValueError('audio samples must be finite float32 values')
    return arr


def pcm16(samples):
    """Quantize and clip to signed little-endian 16-bit PCM."""
    arr = as_samples(samples)
    return np.clip(np.rint(np.clip(arr, -1, 1) * 32768), -32768, 32767).astype('<i2')


def from_pcm16(samples):
    """Decode signed 16-bit integer samples (not raw bytes) into float32."""
    arr = np.asarray(samples)
    if arr.dtype.kind != 'i' or arr.dtype.itemsize != 2:
        raise ValueError('expected signed 16-bit integer PCM array')
    return as_samples(arr.astype(np.float32) / 32768)


def wav_bytes(samples, sample_rate):
    """Encode mono or multichannel audio to a self-describing PCM16 WAV block."""
    sample_rate = positive_int(sample_rate, 'sample_rate')
    arr = pcm16(samples)
    stream = io.BytesIO()
    with wave.open(stream, 'wb') as handle:
        handle.setnchannels(1 if arr.ndim == 1 else arr.shape[1])
        handle.setsampwidth(2)
        handle.setframerate(sample_rate)
        handle.writeframes(arr.tobytes(order='C'))
    return stream.getvalue()


def from_wav_bytes(data):
    """Decode PCM16 WAV bytes to (samples, sample_rate); reject truncated data."""
    with wave.open(io.BytesIO(data), 'rb') as handle:
        if handle.getsampwidth() != 2 or handle.getcomptype() != 'NONE':
            raise ValueError('only uncompressed PCM16 WAV is supported')
        channels = handle.getnchannels()
        frames = handle.getnframes()
        rate = handle.getframerate()
        raw = handle.readframes(frames)
    if len(raw) != frames * channels * 2:
        raise ValueError('truncated PCM16 WAV data')
    arr = np.frombuffer(raw, dtype='<i2')
    if channels != 1:
        arr = arr.reshape(frames, channels)
    return from_pcm16(arr), rate


def read_wav(path):
    return from_wav_bytes(Path(path).read_bytes())


def write_wav(path, samples, sample_rate):
    """Write PCM16 WAV, creating parent directories; return the output path."""
    data = wav_bytes(samples, sample_rate)
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    return path


def gain(samples, sample_rate, factor=1.0):
    """Multiply samples without clipping; return a composable audio pair."""
    rate = positive_int(sample_rate, 'sample_rate')
    with np.errstate(over='ignore', invalid='ignore'):
        out = as_samples(samples) * float(factor)
    return as_samples(out), rate


def to_mono(samples, sample_rate):
    """Average channels (not samples in time)."""
    rate = positive_int(sample_rate, 'sample_rate')
    arr = as_samples(samples)
    if arr.ndim == 2:
        arr = arr.mean(axis=1, dtype=np.float64).astype(np.float32)
    return arr, rate


def resample(samples, sample_rate, target_rate):
    """Polyphase resampling along the frame axis; preserves channel layout."""
    from math import gcd
    rate = positive_int(sample_rate, 'sample_rate')
    target = positive_int(target_rate, 'target_rate')
    arr = as_samples(samples)
    if rate == target or not len(arr):
        return arr, target
    from scipy.signal import resample_poly
    divisor = gcd(rate, target)
    out = resample_poly(arr, target // divisor, rate // divisor, axis=0)
    return as_samples(out), target
