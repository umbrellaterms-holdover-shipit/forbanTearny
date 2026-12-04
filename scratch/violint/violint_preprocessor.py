
import sys
import subprocess
import json
from pathlib import Path

import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfilt


# --------------------------------------------------
# Input
# --------------------------------------------------

# Configuration
from forbantearny.config import resource_path

SOURCE = resource_path("assets") / "audio/you_dont_need_to_think.wav"
RANDOM_SEED = 42
source = Path(SOURCE)

if source.suffix.lower() == ".wav":
    sample_rate, audio = wavfile.read(source)

    if np.issubdtype(audio.dtype, np.integer):
        info = np.iinfo(audio.dtype)
        audio = audio.astype(np.float64) / max(
            abs(info.min), info.max
        )
    else:
        audio = audio.astype(np.float64)

else:
    probe = subprocess.check_output([
        "ffprobe", "-v", "error",
        "-select_streams", "a:0",
        "-show_entries", "stream=sample_rate",
        "-of", "json",
        str(source),
    ])

    sample_rate = int(
        json.loads(probe)["streams"][0]["sample_rate"]
    )

    raw = subprocess.check_output([
        "ffmpeg", "-v", "error",
        "-i", str(source),
        "-f", "f32le",
        "-acodec", "pcm_f32le",
        "-ac", "1",
        "-",
    ])

    audio = np.frombuffer(raw, dtype=np.float32).astype(
        np.float64
    )


# Convert stereo to mono.
if audio.ndim == 2:
    audio = audio.mean(axis=1)

if len(audio) == 0:
    raise ValueError("Input audio is empty")

if not np.all(np.isfinite(audio)):
    raise ValueError("Input contains invalid audio samples")

# Remove DC offset.
audio = audio - np.mean(audio)

duration = len(audio) / sample_rate
rms = np.sqrt(np.mean(audio**2))

rng = np.random.default_rng(42)


# --------------------------------------------------
# 1. Random noise
# --------------------------------------------------

noise = rng.standard_normal(len(audio))

# Match the input's RMS loudness.
noise /= np.sqrt(np.mean(noise**2)) + 1e-12
noise *= rms


# --------------------------------------------------
# 2. Altered version of original
# --------------------------------------------------

altered = audio.copy()

# Change the frequency balance.
# High-pass removes some low-frequency body.
low_cut = min(180.0, sample_rate * 0.15)

sos = butter(
    2,
    low_cut,
    btype="highpass",
    fs=sample_rate,
    output="sos",
)

altered = sosfilt(sos, altered)

# Low-pass removes some high-frequency detail.
high_cut = min(3500.0, sample_rate * 0.35)

sos = butter(
    3,
    high_cut,
    btype="lowpass",
    fs=sample_rate,
    output="sos",
)

altered = sosfilt(sos, altered)

# Nonlinear distortion changes harmonic structure.
drive = 2.0

altered = np.tanh(drive * altered) / drive

# Short delayed signal creates comb-filter coloration.
delay_samples = max(1, int(sample_rate * 0.007))

delayed = np.zeros_like(altered)
delayed[delay_samples:] = altered[:-delay_samples]

altered = 0.80 * altered + 0.20 * delayed

# Mix some original audio back in, keeping it recognizable.
altered = 0.75 * altered + 0.25 * audio

# Match the original RMS loudness.
altered_rms = np.sqrt(np.mean(altered**2))

if altered_rms > 1e-12:
    altered *= rms / altered_rms


# --------------------------------------------------
# Export
# --------------------------------------------------

# Apply a common gain if necessary to prevent clipping,
# preserving the relative loudness of the three signals.
peak = max(
    np.max(np.abs(audio)),
    np.max(np.abs(noise)),
    np.max(np.abs(altered)),
)

gain = min(1.0, 0.98 / (peak + 1e-12))

noise = (noise * gain).astype(np.float32)
altered = (altered * gain).astype(np.float32)

noise_path = source.with_name(source.stem + "_noise.wav")
altered_path = source.with_name(source.stem + "_altered.wav")

wavfile.write(noise_path, sample_rate, noise)
wavfile.write(altered_path, sample_rate, altered)

print(f"Source: {source}")
print(f"Duration: {duration:.3f} seconds")
print(f"Sample rate: {sample_rate} Hz")
print(f"Random noise: {noise_path}")
print(f"Altered voice: {altered_path}")
