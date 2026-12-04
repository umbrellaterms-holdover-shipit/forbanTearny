"""Validated definitions, independent of file formats and audio devices."""
from dataclasses import dataclass
import math
import re


def number(value, label, low=0, high=math.inf, positive=False):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError(f"{label}: expected a number")
    if not math.isfinite(value) or value < low or value > high or (positive and value == 0):
        raise ValueError(f"{label}: expected {'positive ' if positive else ''}finite value in [{low}, {high}]")
    return value


def safe_name(value):
    if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]*", value):
        raise ValueError("name: use letters, digits, underscores or hyphens, starting with a letter or digit")
    if value.split('.')[0].upper() in {'CON', 'PRN', 'AUX', 'NUL', *(f'COM{i}' for i in range(1,10)), *(f'LPT{i}' for i in range(1,10))}:
        raise ValueError(f"name: {value!r} is reserved on Windows")
    return value


@dataclass(frozen=True)
class Mode:
    frequency: float
    amplitude: float
    decay: float
    phase: float = 0.0

    def __post_init__(self):
        number(self.frequency, 'frequency', positive=True)
        number(self.amplitude, 'amplitude')
        number(self.decay, 'modal decay', positive=True)
        number(self.phase, 'phase', low=-math.inf)


@dataclass(frozen=True)
class Bell:
    name: str
    profile: str = 'bell'
    pitch: float = 440.0
    decay: float = 1.5
    brightness: float = 0.5
    inharmonicity: float = 0.3
    strike: float = 0.7
    modes: tuple[Mode, ...] | None = None

    def __post_init__(self):
        safe_name(self.name)
        if self.profile not in ('bell', 'chime', 'glass', 'gong'):
            raise ValueError(f"profile: unknown profile {self.profile!r}")
        number(self.pitch, 'pitch', positive=True)
        number(self.decay, 'decay', positive=True)
        for key in ('brightness', 'inharmonicity', 'strike'):
            number(getattr(self, key), key, high=1)
        if self.modes is not None and (not self.modes or not any(m.amplitude > 0 for m in self.modes)):
            raise ValueError('modes: supply at least one nonzero resonance')
