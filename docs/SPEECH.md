# Local speech (Build 0004)

The public API accepts and returns the shared audio pair `(samples, sample_rate)`.

```python
from forbantearny.audio import record, play
from forbantearny.speech import transcribe, speak

text = transcribe(*record(seconds=5))
if text:
    play(*speak(text))
```

`transcribe(samples, sample_rate, *, engine=None, model=None, root=None, models=None, compute_type=None)` returns English text. `engine='whisper'` uses Faster-Whisper on CPU with int8 by default, local model directory and `local_files_only=True`. `engine='vosk'` uses a local Vosk model and a fresh recognizer for each utterance, collecting both completed chunks and the final result. Stereo is averaged and input is resampled to 16 kHz using polyphase filtering. Audio is clipped to the nominal range for recognition. Empty audio returns an empty string. This API does not expose streaming recognition or timestamps yet.

`speak(text, *, engine=None, model=None, voice=None, speed=None, root=None, models=None)` returns mono float32 audio and its native sample rate. The only TTS adapter currently implemented is Kokoro ONNX. Model choices are `fp32`, `fp16`, `int8`; default is `fp32` to favor CPU compatibility (not verified on real runtime). The model filenames match the English downloader. Voice defaults to `af_sarah`, speed to `1.0`. Neither saves nor plays audio automatically. Empty text and invalid speed are rejected.

Settings come from `[stt]` / `[tts]` in config.toml; explicit arguments take precedence. `models` overrides the shared models directory. Model names are constrained to the existing inventory. Required nonempty model assets are checked before loading, but presence does not prove model integrity. No wrapper downloads model weights or calls a remote API. Backend dependencies may have their own initialization/resource requirements; real offline inference has not been tested. Install the `speech` extra and prepare models separately on your machine. Piper and spaCy adapters are not implemented in this build.

Backend imports are deferred until use. One model per backend is cached in the current process; `clear_model_cache()` releases the cache's references, not necessarily all native runtime allocations. The cache does not notice replacement of a file at the same path. No thread-safety guarantees are made for concurrent inference on a shared model.

## Experiment

With dependencies and local weights installed, run `python scratch/demos/speech_roundtrip.py` from the project root (or set `$env:PYTHONPATH = "src"` first). Set `TEXT` to a real or invented sentence. Kokoro synthesizes it, the script saves `apex-ignore/runtime/speech-demo/utterance.wav`, and available Whisper and Vosk models each attempt to recognize it. Compare what the recognizers invent or omit. Set `PLAY = True` to hear it. Missing Kokoro weights are reported before any synthesis; unavailable recognizers are skipped. Other runtime errors are intentionally not hidden.

## Origin and validation

Backend calls are based on `src/apexdev/gensound/word_sayer2.py`, `src/apexdev/emdremember/listener.py`, and `scratch/speech/photractor1.py`. Legacy implementations are unchanged. Tests exercise local path selection, cached model creation, mock backend arguments and responses, real resampling, PCM chunking and final-result handling. No model weights, actual phonemizer/ONNX/Whisper/Vosk inference, live audio hardware or Windows runtime were available for testing.

## Streaming Vosk (Build 0008)

`open_vosk(model=None, root=None, models=None)` creates a fresh recognizer using shared local model discovery. `feed_vosk(recognizer, data)` consumes complete mono little-endian PCM16 samples at 16 kHz, returning a completed phrase or empty string. `finish_vosk(recognizer)` flushes the final text. Finite `transcribe` reuses these operations. The old EMDRemember recorder/listener has been replaced; see [CONSOLIDATION.md](CONSOLIDATION.md).
