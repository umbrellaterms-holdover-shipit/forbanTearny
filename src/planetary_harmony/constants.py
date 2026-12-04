"""Named units, protocol limits, and musical intervals used by the application.

Experiment settings live in settings.py; these values describe formats and units.
"""

# Time conversion factors keep UTC fractions and simulated dates in matching units.
MINUTES_PER_HOUR = 60
SECONDS_PER_HOUR = 3600
MICROSECONDS_PER_SECOND = 1_000_000
DAYS_PER_YEAR = 365.2425  # Preserve the reference recording's year conversion.

# Swiss Ephemeris returns (coordinates, flags); longitude is the first coordinate.
EPHEMERIS_COORDINATES_INDEX = 0
ECLIPTIC_LONGITUDE_INDEX = 0
FULL_CIRCLE_DEGREES = 360
ZODIAC_SIGN_COUNT = 12
DEGREES_PER_SIGN = FULL_CIRCLE_DEGREES / ZODIAC_SIGN_COUNT

# MIDI note naming uses scientific pitch notation: MIDI 60 is middle C, C4.
MIDI_MIN_NOTE = 0
MIDI_MAX_NOTE = 127
MIDI_MIN_CHANNEL = 0
MIDI_MAX_CHANNEL = 15
MIDI_PERCUSSION_CHANNEL = 9  # Human-facing channel 10 is reserved for percussion.
MIDI_MIN_VELOCITY = 1  # Velocity zero means note-off rather than an audible note.
MIDI_MAX_VELOCITY = 127
MIDI_OCTAVE_OFFSET = 1
SEMITONES_PER_OCTAVE = 12
GM_MELODIC_BANK = 0
FLUID_OK = 0

# Semitone offsets are named so the editable preset tables read as intervals.
UNISON = 0
MINOR_SECOND = 1
MAJOR_SECOND = 2
MINOR_THIRD = 3
MAJOR_THIRD = 4
PERFECT_FOURTH = 5
TRITONE = 6
PERFECT_FIFTH = 7
MINOR_SIXTH = 8
MAJOR_SIXTH = 9
MINOR_SEVENTH = 10
MAJOR_SEVENTH = 11
OCTAVE = 12
MAJOR_NINTH = 14
MAJOR_TENTH = 16
PERFECT_ELEVENTH = 17
PERFECT_TWELFTH = 19

# Offline audio format; one frame contains one sample for each stereo channel.
STEREO_CHANNELS = 2
PCM_SAMPLE_BYTES = 2
PCM_BITS_PER_BYTE = 8
PCM_SAMPLE_BITS = PCM_SAMPLE_BYTES * PCM_BITS_PER_BYTE
PCM_DTYPE = "<i2"  # Signed 16-bit PCM, explicitly little-endian for WAV.
MIN_AUDIO_FRAMES = 1
INITIAL_FRAME = 0
INITIAL_STEP = 0
STEP_INCREMENT = 1
EXIT_SUCCESS = 0
EXIT_ARGUMENT_ERROR = 2
MIN_POSITIVE_SETTING = 0
MIN_GAIN = 0
