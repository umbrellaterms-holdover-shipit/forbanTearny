# Audio utilities (Build 0003)

Public imports: `from forbantearny.audio import ...`. The package requires NumPy. Recording and playback additionally require sounddevice and a working PortAudio device; the backend is imported only when used.

## Data convention

Pass `(samples, sample_rate)` as two ordinary values. Samples are finite real float32 NumPy arrays, frame-major: `(frames,)` for mono, `(frames, channels)` for multichannel. A one-column array is also accepted; decoding mono WAV canonicalizes to one dimension. The nominal amplitude range is [-1, 1]; processing can exceed it. Integer PCM must be explicitly decoded; output encoding and playback clip. Sample rates are positive integers in Hz. No implicit resampling or channel conversion.

```python
from forbantearny.audio import record, gain, play, write_wav
samples, rate = record(seconds=2)
samples, rate = gain(samples, rate, factor=0.5)
write_wav('quiet.wav', samples, rate)
play(samples, rate)
```

- `as_samples(samples)`: validate and convert float32 (may return a view).
- `pcm16(samples)` / `from_pcm16(samples)`: signed 16-bit array conversion, scale 32768, round and clip to [-32768, 32767]. This is intentionally distinct from legacy bell_lab's symmetric 32767 scale.
- `wav_bytes(samples, sample_rate)` / `from_wav_bytes(data)`: self-describing, uncompressed little-endian PCM16 WAV; decode returns audio pair. No compressed/float/24-bit WAV support; malformed or truncated data raises. Entire block is held in memory.
- `read_wav(path)` / `write_wav(path, samples, sample_rate)`: file equivalents. Write creates parent directories and returns path; it is not an atomic publication operation.
- `gain(samples, sample_rate, factor=1.0)` and `to_mono(samples, sample_rate)`: return an audio pair; mono is arithmetic mean of channels. Neither changes original data.
- `record(seconds=5, sample_rate=None, channels=1, device=None)` / `play(samples, sample_rate, device=None)`: finite blocking convenience operations, not streaming interfaces. `record` returns audio pair; `play` returns None. Devices default to optional `[audio]` config keys `input_device` and `output_device`, otherwise sounddevice defaults. Sample rate for recording defaults to `[audio].sample_rate` or 22050. Explicit arguments take precedence.

## Try it without hardware

From root, install the project or set `$env:PYTHONPATH = "src"`, then:

```powershell
python scratch/demos/audio_ipc_demo.py
```

A half-second stereo tone passes through an actual FileChannel in the same process and becomes a quieter mono tone. Open `apex-ignore/runtime/audio-demo/original.wav` and `apex-ignore/runtime/audio-demo/transformed.wav` or set `PLAY = True` at the top to hear them automatically. Existing output WAV files are replaced on rerun. Change frequencies, gain or duration and observe the differences. No microphone, speech model, paid API or network is used. The temporary channel is removed at exit.

For IPC, both ends must agree on channel capacity; a WAV block has header overhead and can exceed the default 4096-byte limit. This demo sets block size to fit its payload. Do not treat this example as a real-time audio transport or an exactly ordered stream. Build 0002's separate-process demo covers multiprocess IPC.

## Scope and provenance

PCM/WAV utilities follow the existing approaches in `bell_lab/audio.py` and `waves/sound/pipeline.py`; frame-major arrays, explicit conversion and in-memory WAV packets are new. The old implementations are untouched. Hardware wrappers use existing sounddevice dependency instead of creating another PyAudio/Pygame streaming layer. Actual hardware and Windows Python 3.12 remain untested; device tests use a mock backend. The streaming design, resampling, pitch/formant transforms, and migration of existing experiments are deferred.

### Resampling (Build 0004)

`resample(samples, sample_rate, target_rate)` returns an audio pair at the requested rate using SciPy polyphase filtering along the frame axis. Mono and multichannel layouts are preserved; no conversion is needed at equal rates. Empty audio is returned with the target rate. Floating-point overshoot is permitted during processing; clip when encoding or playing.

## Streaming and migration (Build 0008)

`record_chunks(frames=2048, sample_rate=None, channels=1, device=None)` yields consecutive `(samples, rate)` pairs from one open sounddevice stream; use `contextlib.closing` to release the stream when stopping early. Input overflow raises rather than silently corrupting timing. The two Syren implementations have been retired. See [CONSOLIDATION.md](CONSOLIDATION.md) for migrated microphone sweep and EMDRemember scripts.

## Tone experiments (Build 0009)

`stereo_tone(frames, sample_rate, frequencies, phase=(0., 0.))` returns stereo float32 samples and the next pair of phases; carry phases across blocks for frequency changes without phase discontinuity. `loop_tone(frames, sample_rate, frequencies)` rounds each channel to integer cycles per buffer. `pan_stereo(samples, balance)` applies constant-power gains. `play_chunks(chunks, sample_rate, channels=2, device=None)` plays frame-major arrays via a single blocking sounddevice output stream and raises on reported underflow.

Run `python apps/gensound/gensound1.py` (live synthesis) or `python apps/gensound/gensound2.py` (cached loop) from the installed project. Settings and stage sequences are at the top. Stage durations are measured in samples, not wall-clock sleeps. The former callback classes and their runtime setters have been retired; no in-tree callers were found. To experiment with external controls later, supply a generator that reads control values per block. Panning changes are abrupt; phase continuity does not guarantee click-free amplitude changes. Real hardware latency and underflow remain untested. `gensound5`, `gensound6` and the word-sayer variants remain to be consolidated.

## Stereo sweep and phase-aligned export (Build 0010)

Run `python apps/gensound/gensound3.py`. The old Gensound 3 and 4 callback implementations are replaced by this one script. Default preset `SECONDS, DUMP, MIN_DUMP_SECONDS = 12, True, 0` reproduces the first experiment; set `6, False, 8` for the second, or enable `DUMP` to export a repeated excerpt of at least eight seconds. The pan sweep follows sample time in 0.1-second steps rather than wall time. Common oscillator period is calculated exactly from decimal frequencies. The output file `phase_loop_400Hz_404Hz.wav` contains a normalized generated excerpt from the first to second common phase lock (0.25–0.5 s at default frequencies), optionally repeated. Only the first two periods are captured. This is not a guarantee of a seamless loop when balance changes, nor an actual recording of hardware output. The old approximate block-alignment detector, callback class and setters are retired; no in-tree callers were found.

## Layered oscillator mixing (Build 0011)

```python
from forbantearny.audio import mix_tones, play_chunks

def blocks():
    state = None
    for _ in range(100):
        audio, state = mix_tones(1024, 44100, {'left': (400., 0., .3), 'right': (404., 1., .3)}, state)
        yield audio

play_chunks(blocks(), 44100)
```

Targets and returned state are ordinary dictionaries. Preserve state across calls at the same rate; do not mutate it. Frequencies must be finite and in [0, Nyquist]; amplitudes and balances must be finite in [0,1]. Summed values may exceed nominal range; playback and WAV clip. A one-frame block applies the target immediately; frequency changes preserve phase but do not interpolate frequency. The first block and new/removed IDs ramp gain; this is not a claim of perceptual click-free playback.

`python apps/gensound/gensound5.py` performs the original nine-second staged pan/add/crossfade on the sample clock. It saves `operator_session.wav` by default. `python apps/gensound/gensound6.py` polls the existing `oscillators.json` format in the configured runtime directory (default `var`) with its `.lock` convention. Each valid complete snapshot replaces targets, including `[]` for silence; invalid/missing/locked snapshots leave the last good targets active. This is best-effort snapshot reading, not a transactional protocol. The legacy controller writes to `var` relative to its cwd; run both from project root or explicitly align CONFIG_FILE. Ctrl+C stops either experiment. Set DUMP=True for live export, but long sessions then retain all generated samples in memory. WAVs are whole generated sessions (clipped at nominal amplitude), not hardware-confirmed playback or purported seamless loops. The previous approximate loop-export and scripted live test-run helper are retired; use the still-available Gensound 3 for phase-aligned excerpt experimentation or historical Build 0010 for the former classes. Physical hardware and latency remain untested.

## Recorded sound analysis and composition (Build 0019)

Public functions, all independent of devices, UI, speech models and files:

- `rms(samples) -> float`: root mean square across all samples/channels; empty returns 0.
- `estimate_pitch(samples, sample_rate, min_hz=65., max_hz=600., silence_rms=0.005, min_confidence=0.75) -> (hz_or_none, confidence)`: mono average, DC removal, overlap-normalized FFT autocorrelation; earliest strong local peak in bounded lag range, with parabolic interpolation. Confidence is periodicity, not a calibrated probability of speech. Short, quiet, nonperiodic and out-of-range inputs may return None. Octave errors, noisy speech and real-device behavior remain unverified. Bounds must lie below Nyquist; input follows existing finite float convention.
- `crossfade(samples, sample_rate, other, other_rate, overlap_ms=15.) -> (samples, rate)`: equal-power splice with overlap clamped to the shorter recording; 0 concatenates, one frame uses equal gains, empty inputs permitted. Both rates and channel counts must agree; mono one-column arrays canonicalize to 1D. No implicit resampling, clipping or mutation of inputs. Correlated sources can sum above nominal range.
- `shift_speed(samples, sample_rate, factor=1.) -> (samples, rate)`: changes duration and pitch together; 2 is twice as fast/high, 0.5 twice as slow/low. Retains playback rate and channel layout. Uses existing polyphase resampler with rational approximation (denominator <=128), factors 0.25–4. This deliberately corrects the opposite speed interpretation in legacy `waves/sound/pipeline.py`; legacy behavior is unchanged until consumer migration is verified.

Provenance: RMS/periodicity from `scratch/gensound/pitchbench.py` and `apps/gensound/controller1.py`; equal-power splice from `scratch/voice_learning/keratinstitch.py`; resampling-based mutation from `src/waves/sound/pipeline.py`. Improvements are independently implemented, not imports of those applications. Legacy consumers remain for the concurrent consolidation effort; no silent behavior changes to them.

### Sound Terrarium

From root with the project installed or PowerShell `$env:PYTHONPATH = "src"`:

```powershell
python scratch/gensound/sound_terrarium.py
```

Requires existing NumPy, SciPy, original pygame; microphone additionally requires sounddevice. No models or input files. Headphones recommended; speaker feedback can influence the microphone. Ten synthetic tones start moving around a bounded world. Higher pitch moves right; louder sound moves up. Silence or unconfident pitch holds the player in place. Arrow keys always move; `M` toggles voice navigation, `Space` captures the most recent up-to-0.65 s of unlabeled microphone audio, `B` toggles breeding, `S` saves the last encountered sound to the configured runtime directory under `sound_terrarium/`, `Delete` releases it, `R` resets, `Esc` exits. Set `USE_MIC=False` for keyboard-only play. `INPUT_DEVICE=None` uses shared configuration/default. Playback uses four nonblocking mono pygame channels; busy channels drop encounters rather than accumulate a backlog. Microphone uses shared `record_chunks` in a bounded worker queue; overflow in the queue discards stale blocks and clears capture history, input failure disables voice control, exit requests stop and joins for up to a second. Actual hardware may block a device read longer than this; worker is daemonized. Pygame output uses its default device independently of shared sounddevice output settings.

Creatures are ordinary dictionaries. A new contact between mature creatures may breed by equal-power splicing followed by a small random speed change. Population capped at 30, recording duration at 1.5 s, each clip normalized to peak 0.7 then edge-faded, and mixer volume 0.22 per channel. No automatic phoneme labels, ML, network, IPC, persistent ecosystem, or new dependencies. The simulation can be imported and exercised without pygame or hardware. No GUI or real-device run was performed in this build; synthetic and simulation tests only.
