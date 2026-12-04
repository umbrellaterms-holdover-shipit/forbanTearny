"""Modal mappings and a shared, deterministic oscillator renderer.

Profile tuples are (frequency ratios, relative amplitudes, decay multipliers).
The bell includes hum, prime, tierce, quint and nominal-like resonances.
Chime ratios follow flexural bar modes; glass has sparse upper resonances;
gong has a dense, long-lived cluster. These are expressive approximations.
"""
import numpy as np
from .models import Mode, number

PROFILES = {
    'bell': ((0.5, 1, 1.2, 1.5, 2, 2.76, 3.0, 4.07, 5.43, 6.79),
             (.45, 1, .65, .35, .8, .3, .22, .18, .12, .08),
             (1.5, 1, .85, .7, .8, .45, .4, .3, .22, .16)),
    'chime': ((1, 2.756, 5.404, 8.933, 13.35), (1, .55, .3, .16, .08), (1, .65, .4, .25, .15)),
    'glass': ((1, 2.32, 4.25, 6.63, 9.38, 12.7), (1, .7, .45, .22, .12, .06), (1, .85, .55, .4, .25, .18)),
    'gong': ((.61, 1, 1.42, 1.78, 2.09, 2.56, 2.91, 3.37, 3.89, 4.13, 4.78, 5.31),
             (.5, 1, .75, .6, .5, .45, .35, .3, .25, .2, .16, .12),
             (1.3, 1.2, 1, .95, .85, .8, .7, .6, .5, .45, .35, .3)),
}


def resolve_modes(bell):
    """Interpolate harmonic anchors toward profile ratios, with profile retained.

    At inharmonicity 0 use 75% rounded harmonic anchors and 25% profile;
    at 1 use the profile plus a small index-dependent stretch. Brightness
    sets spectral rolloff (power 2 to 0.15); strike adds upper-mode damping
    for soft mallets. Upper modes decay faster according to profile tables.
    """
    if bell.modes is not None:
        return bell.modes
    ratios, weights, tails = PROFILES[bell.profile]
    result = []
    for i, (ratio, weight, tail) in enumerate(zip(ratios, weights, tails)):
        anchor = max(.5, round(ratio * 2) / 2)
        blend = .25 + .75 * bell.inharmonicity
        frequency = bell.pitch * (anchor + blend * (ratio - anchor)) * (1 + .002 * bell.inharmonicity * i * i)
        spectral = max(1, ratio) ** (-2 + 1.85 * bell.brightness)
        mallet = np.exp(-.22 * (1 - bell.strike) * max(0, ratio - 1))
        result.append(Mode(frequency, float(weight * spectral * mallet), bell.decay * tail))
    return tuple(result)


def synthesize(bell, sample_rate=44100, max_duration=30.0, peak=.9, fade_seconds=1.0):
    """Render mono float64. Omit modes at/above Nyquist; never fold them down.

    Phases default to zero radians, with no randomness. Explicit modes retain
    their frequencies, relative gains and time constants; the common onset,
    terminal fade and peak normalization still apply. The final fade_seconds
    seconds fade smoothly to zero within the duration cap, clamped to the
    available audio length for short bells.
    """
    if isinstance(sample_rate, bool) or not isinstance(sample_rate, int) or sample_rate < 8000:
        raise ValueError('sample_rate: expected integer >= 8000')
    number(max_duration, 'max_duration', low=.02)
    number(fade_seconds, 'fade_seconds', positive=True)
    number(peak, 'peak', high=.99, positive=True)
    modes = [m for m in resolve_modes(bell) if m.frequency < sample_rate / 2 and m.amplitude > 0]
    if not modes:
        raise ValueError(f'{bell.name}: no audible modes below Nyquist ({sample_rate / 2} Hz)')
    duration = min(max_duration, max(.1, 7 * max(m.decay for m in modes)))
    t = np.arange(max(2, int(duration * sample_rate))) / sample_rate
    audio = np.zeros_like(t)
    # Scaling weights first avoids overflow for unusually large explicit gains.
    weight_scale = max(m.amplitude for m in modes)
    for mode in modes:
        audio += (mode.amplitude / weight_scale) * np.exp(-t / mode.decay) * np.sin(2 * np.pi * mode.frequency * t + mode.phase)
    # Raised cosine attack: 0.4 ms hard mallet through 12 ms soft mallet.
    attack = .0004 + .0116 * (1 - bell.strike) ** 2
    audio *= .5 - .5 * np.cos(np.pi * np.minimum(t / attack, 1))
    fade = max(2, int(min(duration, fade_seconds) * sample_rate))
    fade = min(len(audio), fade)
    audio[-fade:] *= .5 + .5 * np.cos(np.linspace(0, np.pi, fade))
    level = np.max(np.abs(audio))
    if level > 0:
        audio *= peak / level
    return audio
