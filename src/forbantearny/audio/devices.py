"""Optional blocking hardware operations. No device or backend is opened at import."""
import math

from ..config import load_config
from .pcm import as_samples, positive_int
import numpy as np


def _settings(sample_rate, device, kind):
    cfg = load_config().get('audio', {})
    rate = positive_int(cfg.get('sample_rate', 22050) if sample_rate is None else sample_rate, 'sample_rate')
    if device is None:
        device = cfg.get(kind + '_device')
    return rate, device


def record(seconds=5, sample_rate=None, channels=1, device=None):
    """Record a finite duration using sounddevice; return (samples, sample_rate)."""
    rate, device = _settings(sample_rate, device, 'input')
    channels = positive_int(channels, 'channels')
    if not math.isfinite(seconds) or seconds <= 0:
        raise ValueError('seconds must be finite and positive')
    frames = round(seconds * rate)
    if frames < 1:
        raise ValueError('duration must contain at least one sample')
    import sounddevice as sd
    arr = as_samples(sd.rec(frames, samplerate=rate, channels=channels,
                            dtype='float32', device=device, blocking=True))
    if channels == 1 and arr.ndim == 2:
        arr = arr[:, 0]
    return arr, rate


def play(samples, sample_rate, device=None):
    """Blocking playback using sounddevice; clip to nominal amplitude at output."""
    rate, device = _settings(sample_rate, device, 'output')
    arr = as_samples(samples)
    if not len(arr):
        return
    import sounddevice as sd
    sd.play(np.clip(arr, -1, 1), samplerate=rate, device=device, blocking=True)


def record_chunks(frames=2048, sample_rate=None, channels=1, device=None):
    """Yield consecutive audio pairs from one stream; close iterator when done.

    Raise on input overflow rather than silently presenting discontinuous audio.
    """
    rate, device = _settings(sample_rate, device, 'input')
    frames = positive_int(frames, 'frames')
    channels = positive_int(channels, 'channels')
    import sounddevice as sd
    with sd.InputStream(samplerate=rate, channels=channels, dtype='float32', device=device) as stream:
        while True:
            samples, overflow = stream.read(frames)
            if overflow:
                raise RuntimeError('Audio input overflow; recording interrupted')
            arr = as_samples(samples)
            yield (arr[:, 0] if channels == 1 and arr.ndim == 2 else arr), rate


def play_chunks(chunks, sample_rate=None, channels=2, device=None):
    """Write consecutive float audio blocks to one blocking output stream."""
    rate, device = _settings(sample_rate, device, 'output')
    channels = positive_int(channels, 'channels')
    import sounddevice as sd
    with sd.OutputStream(samplerate=rate, channels=channels, dtype='float32', device=device) as stream:
        for samples in chunks:
            arr = as_samples(samples)
            if arr.ndim == 1:
                arr = arr[:, None]
            if arr.shape[1] != channels:
                raise ValueError('audio block channel mismatch')
            if len(arr) and stream.write(np.ascontiguousarray(np.clip(arr, -1, 1))):
                raise RuntimeError('Audio output underflow; playback interrupted')
