
import numpy as np
from scipy.ndimage import gaussian_filter1d
from scipy.signal import stft


def audio_features(audio, sample_rate):
    audio = np.asarray(audio, dtype=np.float64)

    if audio.ndim != 1 or len(audio) == 0:
        raise ValueError("Expected nonempty mono audio")

    if not np.all(np.isfinite(audio)):
        raise ValueError("Audio contains invalid samples")

    # Roughly 75-150 ms analysis window.
    n_fft = 2 ** int(np.ceil(np.log2(sample_rate * 0.075)))
    hop = max(1, round(sample_rate * 0.020))

    frequencies, times, spectrum = stft(
        audio,
        fs=sample_rate,
        nperseg=n_fft,
        noverlap=n_fft - hop,
        boundary="zeros",
        padded=True,
    )

    power = np.abs(spectrum) ** 2

    # Analyze frequencies from 60 Hz to 8 kHz.
    low = 60.0
    high = min(8000.0, sample_rate * 0.48)

    valid = (frequencies >= low) & (frequencies <= high)

    frequencies = frequencies[valid]
    selected_power = power[valid]

    # Average the spectrum over time.
    mean_power = np.mean(selected_power, axis=1)

    # Map frequencies onto a logarithmic axis.
    # 24 bins per octave = 2 bins per semitone.
    bins_per_octave = 24

    bin_count = (
        int(np.ceil(bins_per_octave * np.log2(high / low)))
        + 1
    )

    indices = np.floor(
        bins_per_octave * np.log2(frequencies / low)
    ).astype(int)

    spectrum_shape = np.bincount(
        indices,
        weights=mean_power,
        minlength=bin_count,
    )[:bin_count]

    # Smooth individual frequency peaks into broad bands.
    spectrum_shape = gaussian_filter1d(
        spectrum_shape,
        sigma=2.0,
    )

    spectrum_shape = np.sqrt(
        np.maximum(spectrum_shape, 0.0)
    )

    # Normalize the spectrum independently of volume.
    spectrum_shape /= (
        np.linalg.norm(spectrum_shape) + 1e-12
    )

    # Relative loudness envelope over time.
    rms_envelope = np.sqrt(np.mean(power, axis=0))
    rms_envelope /= np.max(rms_envelope) + 1e-12

    # Spectral flatness distinguishes tonal sounds from noise.
    frame_energy = np.mean(selected_power, axis=0)

    active = frame_energy > max(
        np.max(frame_energy) * 1e-3,
        1e-16,
    )

    active_power = selected_power[:, active]

    if active_power.size:
        flatness = np.exp(
            np.mean(np.log(active_power + 1e-20), axis=0)
        ) / (
            np.mean(active_power, axis=0) + 1e-20
        )

        flatness = float(
            np.mean(np.clip(flatness, 0.0, 1.0))
        )
    else:
        flatness = 0.0

    loudness = float(np.sqrt(np.mean(audio**2)))

    return spectrum_shape, rms_envelope, flatness, loudness


def spectral_similarity(a, b, max_shift_semitones=24):
    """Compare spectral shapes while allowing pitch shifts."""

    bins_per_semitone = 2
    maximum = int(round(
        max_shift_semitones * bins_per_semitone
    ))

    best_score = 0.0
    best_shift = 0

    for shift in range(-maximum, maximum + 1):

        if shift > 0:
            score = np.dot(a[shift:], b[:-shift])

        elif shift < 0:
            score = np.dot(a[:shift], b[-shift:])

        else:
            score = np.dot(a, b)

        if score > best_score:
            best_score = float(score)
            best_shift = shift

    return (
        float(np.clip(best_score, 0.0, 1.0)),
        best_shift / bins_per_semitone,
    )


def dynamic_similarity(a, b):
    """Compare volume changes independently of duration."""

    x = np.linspace(0.0, 1.0, 64)

    a = np.interp(
        x,
        np.linspace(0.0, 1.0, len(a)),
        a,
    )

    b = np.interp(
        x,
        np.linspace(0.0, 1.0, len(b)),
        b,
    )

    return float(
        np.clip(1.0 - np.mean(np.abs(a - b)), 0.0, 1.0)
    )


def sound_similarity(
    target,
    generated,
    sample_rate=44100,
    max_shift_semitones=24,
):
    """Compare two mono sounds, returning scores from 0 to 1."""

    target = np.asarray(target, dtype=np.float64)
    generated = np.asarray(generated, dtype=np.float64)

    if target.ndim != 1 or generated.ndim != 1:
        raise ValueError("Expected mono audio arrays")

    if not len(target) or not len(generated):
        raise ValueError("Audio cannot be empty")

    if not (
        np.all(np.isfinite(target))
        and np.all(np.isfinite(generated))
    ):
        raise ValueError("Audio must contain finite values")

    a, envelope_a, flatness_a, loudness_a = audio_features(
        target, sample_rate
    )

    b, envelope_b, flatness_b, loudness_b = audio_features(
        generated, sample_rate
    )

    # Special handling for silence.
    if loudness_a < 1e-7 or loudness_b < 1e-7:
        score = (
            1.0
            if max(loudness_a, loudness_b) < 1e-7
            else 0.0
        )

        return {
            "total": score,
            "timbre": score,
            "dynamics": score,
            "loudness": score,
            "tonality": score,
            "best_shift_semitones": 0.0,
        }

    timbre, shift = spectral_similarity(
        a, b, max_shift_semitones
    )

    dynamics = dynamic_similarity(
        envelope_a, envelope_b
    )

    # Compare loudness ratios, not absolute differences.
    loudness = float(np.exp(
        -abs(np.log(
            (loudness_a + 1e-12) /
            (loudness_b + 1e-12)
        ))
    ))

    tonality = float(np.clip(
        1.0 - abs(flatness_a - flatness_b),
        0.0,
        1.0,
    ))

    total = (
        0.60 * timbre
        + 0.20 * dynamics
        + 0.10 * loudness
        + 0.10 * tonality
    )

    return {
        "total": float(np.clip(total, 0.0, 1.0)),
        "timbre": timbre,
        "dynamics": dynamics,
        "loudness": loudness,
        "tonality": tonality,
        "best_shift_semitones": shift,
    }
