"""PCM export and optional blocking playback, independent of generation."""
import io
import sys
from pathlib import Path
import numpy as np
from scipy.io import wavfile


def pcm16(audio):
    audio = np.asarray(audio)
    if audio.ndim != 1 or not np.all(np.isfinite(audio)):
        raise ValueError('audio must be finite mono samples')
    return np.rint(np.clip(audio, -1, 1) * 32767).astype(np.int16)


def export_wav(path, audio, sample_rate=44100):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    wavfile.write(path, sample_rate, pcm16(audio))


def preview(audio, sample_rate=44100):
    try:
        if sys.platform == 'win32':
            import winsound
            stream = io.BytesIO()
            wavfile.write(stream, sample_rate, pcm16(audio))
            winsound.PlaySound(stream.getvalue(), winsound.SND_MEMORY)
        else:
            try:
                import sounddevice as sd
            except ImportError as exc:
                raise ValueError('Preview requires sounddevice: pip install "bell-lab[preview]"') from exc
            sd.play(audio, sample_rate)
            sd.wait()
    except Exception as exc:
        raise ValueError(f'Audio preview failed; check output device: {exc}') from exc
