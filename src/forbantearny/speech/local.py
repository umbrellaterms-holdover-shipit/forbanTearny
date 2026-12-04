"""CPU-first local speech adapters extracted from the WordSayer, EMDRemember
and photractor experiments. No model identifiers are sent to remote services.
"""
from functools import lru_cache
import json
import math

import numpy as np

from ..audio import as_samples, pcm16, to_mono, resample
from ..audio.pcm import positive_int
from ..config import load_config, project_root, resource_path
from ..resources import WHISPER_MODELS, VOSK_MODELS


def _required(*paths):
    missing = [str(p) for p in paths if not p.is_file() or p.stat().st_size == 0]
    if missing:
        raise FileNotFoundError('Missing local model assets: ' + ', '.join(missing))


@lru_cache(maxsize=1)
def _whisper(path, compute_type):
    from faster_whisper import WhisperModel
    return WhisperModel(str(path), device='cpu', compute_type=compute_type,
                        local_files_only=True)


@lru_cache(maxsize=1)
def _vosk(path):
    from vosk import Model
    return Model(model_path=str(path))


@lru_cache(maxsize=1)
def _kokoro(path, voices):
    from kokoro_onnx import Kokoro
    return Kokoro(str(path), str(voices))


def clear_model_cache():
    """Release cached references; backend runtimes may retain their own resources."""
    for loader in (_whisper, _vosk, _kokoro):
        loader.cache_clear()


def open_vosk(*, model=None, root=None, models=None):
    """Create a fresh streaming recognizer for mono PCM16 at 16 kHz."""
    root = project_root(root)
    model = load_config(root).get('stt', {}).get('vosk_model', VOSK_MODELS[0]) if model is None else model
    if model not in VOSK_MODELS:
        raise ValueError(f'Unknown Vosk model: {model}')
    path = resource_path('models', root=root, override=models) / model
    _required(path / 'am/final.mdl', path / 'conf/model.conf')
    from vosk import KaldiRecognizer
    return KaldiRecognizer(_vosk(path), 16000)


def feed_vosk(recognizer, data):
    """Return a completed phrase, or empty text if the utterance is ongoing."""
    if len(data) % 2:
        raise ValueError('PCM16 payload must contain whole samples')
    if data and recognizer.AcceptWaveform(data):
        return json.loads(recognizer.Result()).get('text', '').strip()
    return ''


def finish_vosk(recognizer):
    return json.loads(recognizer.FinalResult()).get('text', '').strip()


def transcribe(samples, sample_rate, *, engine=None, model=None, root=None,
               models=None, compute_type=None):
    """Return English text from finite float audio using local Whisper or Vosk.

    Audio is converted to mono and resampled to 16 kHz. Each call starts a new
    utterance; streaming/partial results are deliberately not part of this API.
    """
    root = project_root(root)
    cfg = load_config(root).get('stt', {})
    engine = cfg.get('engine', 'whisper') if engine is None else engine
    if engine not in ('whisper', 'vosk'):
        raise ValueError('STT engine must be whisper or vosk')
    if engine == 'whisper':
        model = cfg.get('whisper_model', 'tiny.en') if model is None else model
        if model not in WHISPER_MODELS:
            raise ValueError(f'Unknown Whisper model: {model}')
    else:
        model = cfg.get('vosk_model', VOSK_MODELS[0]) if model is None else model
        if model not in VOSK_MODELS:
            raise ValueError(f'Unknown Vosk model: {model}')
    arr, rate = to_mono(samples, sample_rate)
    if not len(arr):
        return ''
    arr, rate = resample(arr, rate, 16000)
    arr = np.ascontiguousarray(np.clip(arr, -1, 1), dtype=np.float32)
    directory = resource_path('models', root=root, override=models)
    if engine == 'whisper':
        path = directory / f'whisper-{model}-ct2'
        _required(*(path / f for f in ('model.bin', 'config.json', 'tokenizer.json')))
        compute_type = cfg.get('compute_type', 'int8') if compute_type is None else compute_type
        segments, _ = _whisper(path, compute_type).transcribe(arr, language='en', beam_size=5)
        return ' '.join(s.text.strip() for s in segments if s.text.strip())
    rec = open_vosk(model=model, root=root, models=models)
    data = pcm16(arr).tobytes()
    parts = [feed_vosk(rec, data[start:start+8000]) for start in range(0, len(data), 8000)]
    parts.append(finish_vosk(rec))
    return ' '.join(p for p in parts if p)


def speak(text, *, engine=None, model=None, voice=None, speed=None, root=None,
          models=None):
    """Synthesize English text into (mono float32 samples, sample rate).

    Does not play or save audio. Kokoro is the first supported TTS backend.
    """
    root = project_root(root)
    cfg = load_config(root).get('tts', {})
    engine = cfg.get('engine', 'kokoro') if engine is None else engine
    if engine != 'kokoro':
        raise ValueError('TTS engine must be kokoro (Piper is not implemented yet)')
    model = cfg.get('kokoro_model', 'fp32') if model is None else model
    if model not in ('fp32', 'fp16', 'int8'):
        raise ValueError('Kokoro model must be fp32, fp16 or int8')
    voice = cfg.get('voice', 'af_sarah') if voice is None else voice
    speed = float(cfg.get('speed', 1.0) if speed is None else speed)
    if not isinstance(text, str) or not text.strip():
        raise ValueError('text must be a nonempty string')
    if not isinstance(voice, str) or not voice.strip():
        raise ValueError('voice must be a nonempty string')
    if not math.isfinite(speed) or speed <= 0:
        raise ValueError('speed must be finite and positive')
    directory = resource_path('models', root=root, override=models)
    suffix = '' if model == 'fp32' else '.' + model
    path, voices = directory / f'kokoro-v1.0{suffix}.onnx', directory / 'voices-v1.0.bin'
    _required(path, voices)
    samples, rate = _kokoro(path, voices).create(text, voice=voice, speed=speed, lang='en-us')
    arr = as_samples(samples)
    if not len(arr):
        raise RuntimeError('Kokoro returned no audio')
    return to_mono(arr, positive_int(rate, 'sample_rate'))
