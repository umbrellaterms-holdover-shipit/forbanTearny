"""Literal, configurable zodiac pitch mapping and readable MIDI note conversion."""

import math
import re

from . import settings
from .constants import (
    DEGREES_PER_SIGN, FULL_CIRCLE_DEGREES, MIDI_MIN_NOTE, MIDI_MAX_NOTE,
    MIDI_OCTAVE_OFFSET, SEMITONES_PER_OCTAVE, ZODIAC_SIGN_COUNT,
    UNISON, MAJOR_SECOND, MAJOR_THIRD, PERFECT_FOURTH, PERFECT_FIFTH,
    MAJOR_SIXTH, MAJOR_SEVENTH, MINOR_SECOND,
)

# Natural pitches within an octave; sharps/flats add/subtract a semitone.
NATURAL_PITCH_CLASSES = {
    "C": UNISON, "D": MAJOR_SECOND, "E": MAJOR_THIRD, "F": PERFECT_FOURTH,
    "G": PERFECT_FIFTH, "A": MAJOR_SIXTH, "B": MAJOR_SEVENTH,
}
ACCIDENTAL_OFFSETS = {"": UNISON, "#": MINOR_SECOND, "b": -MINOR_SECOND}
NOTE_NAME_PATTERN = re.compile(r"(?P<letter>[A-Ga-g])(?P<accidental>[#b]?)(?P<octave>-?\d+)")


def note_name_to_midi(name: str) -> int:
    """Convert scientific pitch notation, including sharps/flats, to MIDI."""
    match = NOTE_NAME_PATTERN.fullmatch(name.strip())
    if match is None:
        raise ValueError(f"Invalid note name {name!r}; use e.g. C4, F#3, or Bb2")
    pitch_class = NATURAL_PITCH_CLASSES[match["letter"].upper()]
    accidental = ACCIDENTAL_OFFSETS[match["accidental"]]
    octave = int(match["octave"])
    note = (octave + MIDI_OCTAVE_OFFSET) * SEMITONES_PER_OCTAVE + pitch_class + accidental
    if not MIDI_MIN_NOTE <= note <= MIDI_MAX_NOTE:
        raise ValueError(f"Note {name!r} lies outside the MIDI note range")
    return note


def validate_pitch_offsets(offsets) -> tuple[int, ...]:
    """Freeze a twelve-sign table and reject fractional or missing semitones."""
    offsets = tuple(offsets)
    if len(offsets) != ZODIAC_SIGN_COUNT:
        raise ValueError(f"Pitch mapping must contain exactly {ZODIAC_SIGN_COUNT} offsets")
    if any(type(offset) is not int for offset in offsets):
        raise ValueError("Pitch offsets must be integer semitone counts")
    return offsets


def preset_offsets(name: str) -> tuple[int, ...]:
    """Resolve an editable preset, validating it before rendering starts."""
    try:
        offsets = settings.PITCH_PRESETS[name]
    except KeyError as exc:
        raise ValueError(f"Unknown preset {name!r}; choose from {', '.join(settings.PITCH_PRESETS)}") from exc
    return validate_pitch_offsets(offsets)


def zodiac_semitone(longitude: float) -> int:
    """Return the sign index; original offsets equal this chromatic index."""
    if not math.isfinite(longitude):
        raise ValueError("Longitude must be finite")
    return int((longitude % FULL_CIRCLE_DEGREES) // DEGREES_PER_SIGN)


def midi_note(longitude: float, base_note: int | str, offsets=None) -> int:
    """Add the selected sign's explicit offset to the planet's base pitch."""
    if offsets is None:
        offsets = preset_offsets(settings.PRESET)
    if isinstance(base_note, str):
        base_note = note_name_to_midi(base_note)
    note = base_note + offsets[zodiac_semitone(longitude)]
    if not MIDI_MIN_NOTE <= note <= MIDI_MAX_NOTE:
        raise ValueError(f"Mapped note must be in MIDI range {MIDI_MIN_NOTE}..{MIDI_MAX_NOTE}")
    return note


def note_transition(previous: int | None, current: int) -> tuple[tuple[str, int], ...]:
    """Only changed pitches produce events; release the old pitch first."""
    if previous == current:
        return ()
    return (("off", previous), ("on", current)) if previous is not None else (("on", current),)
