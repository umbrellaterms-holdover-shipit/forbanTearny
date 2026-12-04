import pytest

from planetary_harmony.music import midi_note, note_transition, zodiac_semitone
from planetary_harmony.music import note_name_to_midi, preset_offsets, validate_pitch_offsets
from planetary_harmony.settings import PLANETS
from planetary_harmony.instruments import instrument_program, GM_PROGRAMS

# Independent fixtures describe the reference behavior, rather than importing the
# implementation's constants and accidentally testing those values against themselves.
ZODIAC_BOUNDARY_CASES = (
    (0, 0), (29.999, 0), (30, 1), (329.999, 10), (330, 11),
    (359.999, 11), (360, 0), (720, 0), (-1, 11), (-30, 11), (-360, 0), (390, 1),
)
ORIGINAL_VOICE_SETTINGS = (
    (0, 72, 9, 38), (1, 60, 46, 45), (2, 48, 60, 40),
    (3, 48, 42, 46), (4, 36, 19, 36), (5, 60, 89, 37), (6, 48, 90, 33),
)
EXPECTED_PRESETS = {
    "original": (0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
    "major": (0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19),
    "pentatonic": (0, 2, 4, 7, 9, 0, 2, 4, 7, 9, 0, 2),
}
NOTE_NAME_CASES = (("C2", 36), ("C3", 48), ("C4", 60), ("C5", 72),
                   ("F#3", 54), ("Gb3", 54), ("Bb2", 46), ("C-1", 0), ("G9", 127))
GM_PROGRAM_CASES = (("Acoustic Grand Piano", 0), ("Celesta", 8), ("Glockenspiel", 9),
                    ("Orchestral Harp", 46), ("French Horn", 60), ("Cello", 42),
                    ("Church Organ", 19), ("Pad 2 (warm)", 89), ("Pad 3 (polysynth)", 90),
                    ("Gunshot", 127))
SIGN_COUNT = 12
SIGN_DEGREES = 30
LOWEST_MIDI_NOTE = 0
HIGHEST_MIDI_NOTE = 127
MIDDLE_C = 60
C_SHARP = 61
EARLY_ARIES = 1
LATE_ARIES = 29
INSTRUMENT_COUNT = 128
FIRST_PENTATONIC_REPEAT = 150
INCOMPLETE_OFFSETS = (0,)
FRACTIONAL_OFFSETS = (0.5,) * SIGN_COUNT


@pytest.mark.parametrize("degrees,expected", ZODIAC_BOUNDARY_CASES)
def test_zodiac_mapping(degrees, expected):
    assert zodiac_semitone(degrees) == expected


def test_all_signs_and_planet_configuration():
    # Independent reference values catch accidental changes to named configuration.
    assert [(p.channel, note_name_to_midi(p.base_note), instrument_program(p.instrument), p.velocity)
            for p in PLANETS] == list(ORIGINAL_VOICE_SETTINGS)
    for planet in PLANETS:
        for sign in range(SIGN_COUNT):
            assert midi_note(sign * SIGN_DEGREES, planet.base_note) == note_name_to_midi(planet.base_note) + sign
            assert LOWEST_MIDI_NOTE <= midi_note(sign * SIGN_DEGREES, planet.base_note) <= HIGHEST_MIDI_NOTE


def test_transitions():
    assert note_transition(None, MIDDLE_C) == (("on", MIDDLE_C),)
    assert note_transition(MIDDLE_C, MIDDLE_C) == ()
    assert note_transition(MIDDLE_C, C_SHARP) == (("off", MIDDLE_C), ("on", C_SHARP))
    assert note_transition(midi_note(EARLY_ARIES, MIDDLE_C), midi_note(LATE_ARIES, MIDDLE_C)) == ()


@pytest.mark.parametrize("value", [float("nan"), float("inf"), -float("inf")])
def test_invalid_longitude(value):
    with pytest.raises(ValueError):
        zodiac_semitone(value)


@pytest.mark.parametrize("name,expected", NOTE_NAME_CASES)
def test_readable_note_names(name, expected):
    assert note_name_to_midi(name) == expected


@pytest.mark.parametrize("name", ("H4", "C", "C#", "C10", "C-2", "C4junk"))
def test_invalid_note_names(name):
    with pytest.raises(ValueError):
        note_name_to_midi(name)


@pytest.mark.parametrize("name,program", GM_PROGRAM_CASES)
def test_gm_instrument_names(name, program):
    assert instrument_program(name) == program
    assert instrument_program(name.lower()) == program


def test_instrument_catalog_is_complete():
    assert len(GM_PROGRAMS) == INSTRUMENT_COUNT
    assert sorted(GM_PROGRAMS.values()) == list(range(INSTRUMENT_COUNT))
    with pytest.raises(ValueError, match="--list-instruments"):
        instrument_program("Imaginary instrument")


@pytest.mark.parametrize("name,expected", EXPECTED_PRESETS.items())
def test_presets_map_every_sign(name, expected):
    offsets = preset_offsets(name)
    assert offsets == expected
    for sign, offset in enumerate(expected):
        assert midi_note(sign * SIGN_DEGREES, "C4", offsets) == MIDDLE_C + offset


def test_repeated_preset_pitch_stays_sustained():
    offsets = preset_offsets("pentatonic")
    first = midi_note(LOWEST_MIDI_NOTE, "C4", offsets)
    repeated = midi_note(FIRST_PENTATONIC_REPEAT, "C4", offsets)
    assert note_transition(first, repeated) == ()


@pytest.mark.parametrize("offsets", (INCOMPLETE_OFFSETS, FRACTIONAL_OFFSETS))
def test_invalid_pitch_tables(offsets):
    with pytest.raises(ValueError):
        validate_pitch_offsets(offsets)


def test_unknown_preset():
    with pytest.raises(ValueError, match="Unknown preset"):
        preset_offsets("missing")
