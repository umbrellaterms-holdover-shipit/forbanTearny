
from pathlib import Path

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from math import gcd

if __package__:
    from .violint_similarity2 import sound_similarity
else:
    from violint_similarity2 import sound_similarity


# ============================================================
# Configuration
# ============================================================

from forbantearny.config import resource_path

FOLDER = resource_path("assets") / "audio"

ORIGINAL = "you_dont_need_to_think.wav"

TEST_FILES = [
    "you_dont_need_to_think_pitched.wav",
    "you_dont_need_to_think_altered.wav",
    "you_dont_need_to_think_noise.wav",
]


# ============================================================
# Audio loading
# ============================================================

def load_audio(path, target_rate=None):
    sample_rate, audio = wavfile.read(path)

    if np.issubdtype(audio.dtype, np.integer):
        info = np.iinfo(audio.dtype)
        audio = audio.astype(np.float64) / max(
            abs(info.min), info.max
        )
    else:
        audio = audio.astype(np.float64)

    # Stereo to mono
    if audio.ndim == 2:
        audio = audio.mean(axis=1)

    if target_rate is not None and sample_rate != target_rate:
        divisor = gcd(sample_rate, target_rate)

        audio = resample_poly(
            audio,
            target_rate // divisor,
            sample_rate // divisor,
        )

        sample_rate = target_rate

    return sample_rate, audio


# ============================================================
# Test
# ============================================================

sample_rate, original = load_audio(FOLDER / ORIGINAL)

results = []

for filename in TEST_FILES:
    _, comparison = load_audio(
        FOLDER / filename,
        target_rate=sample_rate,
    )

    scores = sound_similarity(
        original,
        comparison,
        sample_rate=sample_rate,
    )

    results.append((filename, scores))


# ============================================================
# Results
# ============================================================

print()
print("SOUND SIMILARITY TEST")
print("=" * 105)
print(f"Reference: {ORIGINAL}")
print(f"Sample rate: {sample_rate} Hz")
print()

print(
    f"{'File':<42}"
    f"{'Total':>9}"
    f"{'Timbre':>10}"
    f"{'Dynamics':>10}"
    f"{'Loudness':>11}"
    f"{'Tonality':>10}"
    f"{'Shift':>10}"
)

print("-" * 105)

for filename, scores in results:
    print(
        f"{filename:<42}"
        f"{scores['total']:>9.3f}"
        f"{scores['timbre']:>10.3f}"
        f"{scores['dynamics']:>10.3f}"
        f"{scores['loudness']:>11.3f}"
        f"{scores['tonality']:>10.3f}"
        f"{scores['best_shift_semitones']:>+9.1f}"
    )


print()
print("RANKING")
print("=" * 60)

ranked = sorted(
    results,
    key=lambda item: item[1]["total"],
    reverse=True,
)

for rank, (filename, scores) in enumerate(ranked, 1):
    print(f"{rank}. {filename}: {scores['total']:.4f}")


print()
print("EXPECTED RANKING")
print("1. Pitched  - very high similarity")
print("2. Altered  - moderate/high similarity")
print("3. Noise    - low similarity")

actual_order = [name for name, _ in ranked]

if actual_order == TEST_FILES:
    print("\nPASS: Ranking matches expectations.")
else:
    print("\nCHECK: Ranking differs from expectations.")

print()
