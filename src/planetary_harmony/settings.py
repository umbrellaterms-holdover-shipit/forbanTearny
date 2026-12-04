"""Central experiment settings. Edit this file, then restart the application.

CLI flags override defaults; the SOUNDFONT environment variable overrides its path.
Preset tables are literal offsets, never a source of automatic composition.
"""

from dataclasses import dataclass
from datetime import datetime

import swisseph as swe

from .constants import (
    UNISON, MINOR_SECOND, MAJOR_SECOND, MINOR_THIRD, MAJOR_THIRD,
    PERFECT_FOURTH, TRITONE, PERFECT_FIFTH, MINOR_SIXTH, MAJOR_SIXTH,
    MINOR_SEVENTH, MAJOR_SEVENTH, OCTAVE, MAJOR_NINTH, MAJOR_TENTH,
    PERFECT_ELEVENTH, PERFECT_TWELFTH,
)

# LULLABY EXPERIMENT: 40 astronomical years over 4 minutes.
# Keep the chromatic pitch mapping for occasional unexpected harmonies,
# but use softer instruments and velocities for a quiet foundation.
# UTC sky starting point. Changing it selects a different astronomical history.
START = datetime.fromisoformat("2026-10-21T12:00:00+00:00")
# Total simulated span, at 365.2425 days/year. Zero freezes it; negatives reverse it.
YEARS = 200.0
# Audio seconds: increasing this at fixed YEARS makes the sky evolve more slowly.
DURATION = 40*60.0
SOUNDFONT = "C:/SoundFonts/GeneralUser-GS/GeneralUser-GS.sf2"
OUTPUT = "planetary_lullaby.wav"  # Existing outputs are overwritten.
PRESET = "original"  # Default for --preset; use any key from PITCH_PRESETS below.
LIST_INSTRUMENTS = False  # Default for --list-instruments; normally record audio.

# Higher sample rates increase resolution/file size, without changing note pitches.
SAMPLE_RATE = 22050
GAIN = 0.27  # Master amplitude; raising this can clip the output.
REVERB = True  # Ambient sound within the recording; no extra release time is added.
POLYPHONY = 128  # Maximum simultaneous synth voices, including releasing notes.
# Sky sampling interval in audio seconds. Smaller values detect sign crossings
# sooner at higher CPU cost. Unchanged pitches are never re-triggered.
UPDATE_INTERVAL = 0.2

# Exactly twelve semitone offsets, in Aries-through-Pisces order. Edit any table
# or add your own key; --preset selects it. Named intervals are defined in constants.py.
PITCH_PRESETS = {
    "original": (
        UNISON, MINOR_SECOND, MAJOR_SECOND, MINOR_THIRD, MAJOR_THIRD,
        PERFECT_FOURTH, TRITONE, PERFECT_FIFTH, MINOR_SIXTH, MAJOR_SIXTH,
        MINOR_SEVENTH, MAJOR_SEVENTH,
    ),
    "major": (
        UNISON, MAJOR_SECOND, MAJOR_THIRD, PERFECT_FOURTH, PERFECT_FIFTH,
        MAJOR_SIXTH, MAJOR_SEVENTH, OCTAVE, MAJOR_NINTH, MAJOR_TENTH,
        PERFECT_ELEVENTH, PERFECT_TWELFTH,
    ),
    # Repeat 0,2,4,7,9 without adding octaves or correcting the resulting harmony.
    "pentatonic": (
        UNISON, MAJOR_SECOND, MAJOR_THIRD, PERFECT_FIFTH, MAJOR_SIXTH,
        UNISON, MAJOR_SECOND, MAJOR_THIRD, PERFECT_FIFTH, MAJOR_SIXTH,
        UNISON, MAJOR_SECOND,
    ),
}


@dataclass(frozen=True)
class Planet:
    """One sustained voice, using scientific pitch notation (middle C = C4).

    instrument is a name from --list-instruments; velocity is attack strength,
    1–127. Set enabled=False to omit both sky calculation and synthesis.
    """

    name: str
    body: int
    channel: int
    base_note: str
    instrument: str
    velocity: int
    enabled: bool = True


# MIDI channels are zero-indexed and must be unique among enabled voices.
MERCURY_CHANNEL = 0
VENUS_CHANNEL = 1
MARS_CHANNEL = 2
JUPITER_CHANNEL = 3
SATURN_CHANNEL = 4
URANUS_CHANNEL = 5
NEPTUNE_CHANNEL = 6
# Velocity controls attack volume/timbre per voice, independently of master GAIN.
MERCURY_VELOCITY = 12
VENUS_VELOCITY = 8
MARS_VELOCITY = 13
JUPITER_VELOCITY = 18
SATURN_VELOCITY = 24
URANUS_VELOCITY = 56
NEPTUNE_VELOCITY = 36

# Channel 9 is reserved for GM percussion. Keep all these voices melodic.
# These are a lullaby orchestration; the original numeric reference remains archived.
# Mercury is the quieter, higher music-box voice that supplies small surprises.
PLANETS = (
    Planet(name="Mercury", body=swe.MERCURY, channel=MERCURY_CHANNEL,
           base_note="C5", instrument="Music Box", velocity=MERCURY_VELOCITY, enabled=True),
    Planet(name="Venus", body=swe.VENUS, channel=VENUS_CHANNEL,
           base_note="C4", instrument="Orchestral Harp", velocity=VENUS_VELOCITY, enabled=True),
    Planet(name="Mars", body=swe.MARS, channel=MARS_CHANNEL,
           base_note="C3", instrument="Pad 4 (choir)", velocity=MARS_VELOCITY, enabled=True),
    Planet(name="Jupiter", body=swe.JUPITER, channel=JUPITER_CHANNEL,
           base_note="C3", instrument="Cello", velocity=JUPITER_VELOCITY, enabled=True),
    Planet(name="Saturn", body=swe.SATURN, channel=SATURN_CHANNEL,
           base_note="C2", instrument="String Ensemble 1", velocity=SATURN_VELOCITY, enabled=True),
    Planet(name="Uranus", body=swe.URANUS, channel=URANUS_CHANNEL,
           base_note="C4", instrument="Pad 2 (warm)", velocity=URANUS_VELOCITY, enabled=True),
    Planet(name="Neptune", body=swe.NEPTUNE, channel=NEPTUNE_CHANNEL,
           base_note="C3", instrument="Pad 1 (new age)", velocity=NEPTUNE_VELOCITY, enabled=True),
)
