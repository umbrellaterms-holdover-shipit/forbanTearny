
"""Pitch-tolerant sound similarity using NumPy and SciPy.

Loudness is diagnostic only unless loudness_weight > 0.
Both clips must use the same sample rate.
"""

import numpy as np
from scipy.ndimage import gaussian_filter1d
from scipy.signal import stft


BINS_PER_OCTAVE = 24
SEGMENTS = 8
EPS = 1e-15


def _normalize_distribution(x):
    total = np.sum(x, axis=-1, keepdims=True)
    return x / np.where(total > EPS, total, 1.0)


def _shape(power):
    # Compress dynamic range without hiding spectral peaks.
    return _normalize_distribution(
        np.maximum(power, 0.0) ** 0.75
    )


def extract_features(audio, sample_rate=44100):
    """Analyze audio once, producing reusable features."""

    audio = np.asarray(audio, dtype=np.float64)
    sample_rate = int(sample_rate)

    if audio.ndim != 1 or not len(audio):
        raise ValueError("Expected nonempty mono audio")

    if not np.all(np.isfinite(audio)):
        raise ValueError("Audio must contain finite samples")

    if sample_rate < 4000:
        raise ValueError("Sample rate must be at least 4000")

    rms = float(np.sqrt(np.mean(audio ** 2)))

    # --------------------------------------------------
    # Short-time Fourier transform
    # --------------------------------------------------

    n_fft = 2 ** int(
        np.ceil(np.log2(sample_rate * 0.075))
    )

    hop = max(1, int(round(sample_rate * 0.020)))
    window_size = min(n_fft, len(audio))

    frequencies, _, spectrum = stft(
        audio,
        fs=sample_rate,
        window="hann",
        nperseg=window_size,
        noverlap=max(0, window_size - hop),
        nfft=n_fft,
        boundary="zeros",
        padded=True,
    )

    power = np.abs(spectrum) ** 2

    # --------------------------------------------------
    # Log-frequency representation
    # --------------------------------------------------

    low = 60.0
    high = min(12000.0, sample_rate * 0.48)

    valid = (
        (frequencies >= low)
        & (frequencies <= high)
    )

    relevant_power = power[valid]
    relevant_freq = frequencies[valid]

    n_bins = (
        int(np.ceil(
            BINS_PER_OCTAVE * np.log2(high / low)
        ))
        + 1
    )

    bin_indices = np.floor(
        BINS_PER_OCTAVE * np.log2(
            relevant_freq / low
        )
    ).astype(int)

    log_power = np.zeros(
        (n_bins, power.shape[1]),
        dtype=np.float64,
    )

    np.add.at(
        log_power,
        bin_indices,
        relevant_power,
    )

    log_power = gaussian_filter1d(
        log_power,
        sigma=1.0,
        axis=0,
    )

    # --------------------------------------------------
    # Overall spectral shape
    # --------------------------------------------------

    global_spectrum = _shape(
        np.mean(log_power, axis=1)
    )

    # --------------------------------------------------
    # Changes in timbre over time
    # --------------------------------------------------

    evolution = []
    frame_count = log_power.shape[1]

    for index in range(SEGMENTS):
        start = int(np.floor(
            index * frame_count / SEGMENTS
        ))

        end = int(np.ceil(
            (index + 1) * frame_count / SEGMENTS
        ))

        end = min(
            frame_count,
            max(start + 1, end),
        )

        segment_power = np.mean(
            log_power[:, start:end],
            axis=1,
        )

        evolution.append(_shape(segment_power))

    evolution = np.stack(evolution)

    # --------------------------------------------------
    # Relative loudness envelope
    # --------------------------------------------------

    envelope = np.sqrt(
        np.sum(power, axis=0)
    )

    envelope /= np.max(envelope) + EPS

    envelope = np.interp(
        np.linspace(0, 1, 64),
        np.linspace(0, 1, len(envelope)),
        envelope,
    )

    # --------------------------------------------------
    # Tonality and texture
    # --------------------------------------------------

    frame_energy = np.mean(
        relevant_power,
        axis=0,
    )

    active = frame_energy > max(
        np.max(frame_energy) * 1e-4,
        1e-20,
    )

    if np.any(active):
        p = relevant_power[:, active]

        floor = np.maximum(
            np.mean(
                p,
                axis=0,
                keepdims=True,
            ) * 1e-10,
            1e-30,
        )

        # Spectral flatness:
        # 0-ish = strong peaks
        # higher = noise-like spectrum

        flatness_frames = np.exp(
            np.mean(
                np.log(p + floor),
                axis=0,
            )
        ) / (
            np.mean(p, axis=0) + floor[0]
        )

        flatness = float(np.mean(
            np.clip(flatness_frames, 0.0, 1.0)
        ))

        # Periodicity:
        # FFT of the power spectrum produces
        # the short-time autocorrelation.

        autocorrelation = np.fft.irfft(
            power,
            n=n_fft,
            axis=0,
        )

        lag_min = max(
            2,
            int(sample_rate / 750),
        )

        lag_max = min(
            n_fft // 2,
            int(sample_rate / 70),
        )

        periodicity_frames = np.max(
            autocorrelation[
                lag_min:lag_max + 1
            ],
            axis=0,
        ) / (
            autocorrelation[0] + EPS
        )

        periodicity = float(np.mean(
            np.clip(
                periodicity_frames[active],
                0.0,
                1.0,
            )
        ))

        # Spectral flux:
        # How much spectral shape changes
        # between neighboring frames.

        per_frame_shape = _normalize_distribution(
            log_power.T
        )

        flux_frames = 0.5 * np.sum(
            np.abs(np.diff(
                per_frame_shape,
                axis=0,
            )),
            axis=1,
        )

        active_pairs = (
            active[1:] & active[:-1]
        )

        if np.any(active_pairs):
            flux = float(np.mean(
                flux_frames[active_pairs]
            ))
        else:
            flux = 0.0

    else:
        flatness = 0.0
        periodicity = 0.0
        flux = 0.0

    return {
        "sample_rate": sample_rate,
        "global_spectrum": global_spectrum,
        "evolution": evolution,
        "envelope": envelope,
        "flatness": flatness,
        "periodicity": periodicity,
        "flux": flux,
        "rms": rms,
    }


def _shift_distribution(distribution, shift):
    """Shift frequency bins while preserving overflow energy."""

    n = distribution.shape[-1]

    result = np.zeros(
        distribution.shape[:-1] + (n + 2,),
        dtype=np.float64,
    )

    if shift >= n:
        result[..., -1] = np.sum(
            distribution, axis=-1
        )

    elif shift <= -n:
        result[..., 0] = np.sum(
            distribution, axis=-1
        )

    elif shift > 0:
        result[..., 1 + shift:1 + n] = (
            distribution[..., :n - shift]
        )

        result[..., -1] = np.sum(
            distribution[..., n - shift:],
            axis=-1,
        )

    elif shift < 0:
        cut = -shift

        result[..., 1:1 + n - cut] = (
            distribution[..., cut:]
        )

        result[..., 0] = np.sum(
            distribution[..., :cut],
            axis=-1,
        )

    else:
        result[..., 1:-1] = distribution

    return result


def _js_similarity(p, q):
    """Jensen-Shannon similarity in the range 0..1."""

    p_total = np.sum(p, axis=-1)
    q_total = np.sum(q, axis=-1)

    midpoint = 0.5 * (p + q)

    divergence = 0.5 * (
        np.sum(
            p * np.log(
                (p + EPS) / (midpoint + EPS)
            ),
            axis=-1,
        )
        +
        np.sum(
            q * np.log(
                (q + EPS) / (midpoint + EPS)
            ),
            axis=-1,
        )
    )

    score = np.clip(
        1.0 - divergence / np.log(2),
        0.0,
        1.0,
    )

    return np.where(
        (p_total < EPS) & (q_total < EPS),
        1.0,
        np.where(
            (p_total < EPS) | (q_total < EPS),
            0.0,
            score,
        ),
    )


def _timbre_similarity(
    target,
    generated,
    max_shift_semitones,
):
    if max_shift_semitones < 0:
        raise ValueError(
            "max_shift_semitones cannot be negative"
        )

    shifts = int(round(
        max_shift_semitones
        * BINS_PER_OCTAVE / 12
    ))

    target_global = _shift_distribution(
        target["global_spectrum"], 0
    )

    target_evolution = _shift_distribution(
        target["evolution"], 0
    )

    best_score = -1.0
    best_shift = 0
    best_global = 0.0
    best_evolution = 0.0

    for shift in range(-shifts, shifts + 1):
        generated_global = _shift_distribution(
            generated["global_spectrum"],
            shift,
        )

        generated_evolution = _shift_distribution(
            generated["evolution"],
            shift,
        )

        global_score = float(
            _js_similarity(
                target_global,
                generated_global,
            )
        )

        evolution_score = float(np.mean(
            _js_similarity(
                target_evolution,
                generated_evolution,
            )
        ))

        score = (
            0.70 * global_score
            + 0.30 * evolution_score
        )

        if (
            score > best_score + 1e-12
            or (
                abs(score - best_score) <= 1e-12
                and abs(shift) < abs(best_shift)
            )
        ):
            best_score = score
            best_shift = shift
            best_global = global_score
            best_evolution = evolution_score

    return (
        best_score,
        best_shift * 12 / BINS_PER_OCTAVE,
        best_global,
        best_evolution,
    )


def compare_features(
    target,
    generated,
    max_shift_semitones=24,
    loudness_weight=0.0,
):
    """Compare features previously extracted from audio."""

    if target["sample_rate"] != generated["sample_rate"]:
        raise ValueError(
            "Both clips must use the same sample rate"
        )

    if not 0.0 <= loudness_weight <= 1.0:
        raise ValueError(
            "loudness_weight must be between 0 and 1"
        )

    target_rms = target["rms"]
    generated_rms = generated["rms"]

    # --------------------------------------------------
    # Silence
    # --------------------------------------------------

    if target_rms < 1e-8 or generated_rms < 1e-8:
        score = float(
            target_rms < 1e-8
            and generated_rms < 1e-8
        )

        return {
            "total": score,
            "timbre": score,
            "timbre_global": score,
            "timbre_evolution": score,
            "dynamics": score,
            "loudness": score,
            "tonality": score,
            "best_shift_semitones": 0.0,
        }

    # --------------------------------------------------
    # Timbre
    # --------------------------------------------------

    (
        timbre,
        shift,
        global_score,
        evolution_score,
    ) = _timbre_similarity(
        target,
        generated,
        max_shift_semitones,
    )

    # --------------------------------------------------
    # Dynamics
    # --------------------------------------------------

    envelope_difference = np.mean(
        np.abs(
            target["envelope"]
            - generated["envelope"]
        )
    )

    dynamics = float(np.clip(
        np.exp(-2.0 * envelope_difference),
        0.0,
        1.0,
    ))

    # --------------------------------------------------
    # Tonality
    # --------------------------------------------------

    flatness_difference = abs(
        target["flatness"]
        - generated["flatness"]
    )

    periodicity_difference = abs(
        target["periodicity"]
        - generated["periodicity"]
    )

    flux_difference = abs(
        target["flux"]
        - generated["flux"]
    )

    tonality = float(np.exp(
        -4.0 * flatness_difference
        -2.0 * periodicity_difference
        -2.0 * flux_difference
    ))

    # --------------------------------------------------
    # Loudness (optional)
    # --------------------------------------------------

    loudness = float(
        min(target_rms, generated_rms)
        / max(target_rms, generated_rms)
    )

    # --------------------------------------------------
    # Combined score
    # --------------------------------------------------

    # Geometric combination prevents a terrible match
    # in one dimension from being hidden by others.

    characteristic_score = (
        max(timbre, 1e-6) ** 0.65
        * max(dynamics, 1e-6) ** 0.20
        * max(tonality, 1e-6) ** 0.15
    )

    total = (
        (1.0 - loudness_weight) * characteristic_score
        + loudness_weight * loudness
    )

    return {
        "total": float(np.clip(total, 0.0, 1.0)),
        "timbre": timbre,
        "timbre_global": global_score,
        "timbre_evolution": evolution_score,
        "dynamics": dynamics,
        "loudness": loudness,
        "tonality": tonality,
        "best_shift_semitones": shift,
    }


def sound_similarity(
    target,
    generated,
    sample_rate=44100,
    max_shift_semitones=24,
    loudness_weight=0.0,
):
    """Return a pitch-tolerant acoustic similarity score."""

    reference = extract_features(
        target, sample_rate
    )

    candidate = extract_features(
        generated, sample_rate
    )

    return compare_features(
        reference,
        candidate,
        max_shift_semitones=max_shift_semitones,
        loudness_weight=loudness_weight,
    )
