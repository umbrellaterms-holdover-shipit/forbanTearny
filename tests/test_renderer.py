import os
from dataclasses import replace
from pathlib import Path
from types import SimpleNamespace
import wave

import numpy as np
import pytest

from planetary_harmony import renderer
from planetary_harmony import settings

# Named test fixtures keep format expectations independent from implementation.
FAKE_SOUNDFONT_ID = 1
SYNTH_SUCCESS = 0
LEFT_SAMPLE = 123
RIGHT_SAMPLE = -456
STATIC_LONGITUDE = 15
PARTIAL_DURATION = 0.451
FULL_CHUNK_FRAMES = 4410
FINAL_CHUNK_FRAMES = 1125
EXPECTED_PLANET_COUNT = 7
EVENT_KIND_INDEX = 0
EXPECTED_CHANNELS = 2
EXPECTED_SAMPLE_BYTES = 2
EXPECTED_SAMPLE_RATE = 22050
EXPECTED_PARTIAL_FRAMES = 9945
SINGLE_FRAME = 1
PRE_CROSSING_LONGITUDE = 29
POST_CROSSING_LONGITUDE = 31
TRANSITION_DURATION = 0.5
SECOND_UPDATE_INDEX = 7
FIRST_CHANGE_END_INDEX = 9
EXPECTED_UPDATE_INTERVAL = 0.2
EXPECTED_YEARS = 8
EXPECTED_DAYS_PER_YEAR = 365.2425
MERCURY_CHANNEL = 0
MERCURY_BASE_NOTE = 72
MERCURY_NEXT_NOTE = 73
MERCURY_VELOCITY = 38
EXPECTED_INITIAL_AND_CHANGED_NOTES = 14
SMOKE_DURATION = 0.21
FIRST_PLANET_INDEX = 0
INVALID_VELOCITY = 128
INVALID_CHANNEL = 9
OUT_OF_RANGE_NOTE = "G9"
EXPECTED_MAJOR_MERCURY_NOTE = 74

class FakeSynth:
    """Record synth calls and return a recognizable interleaved stereo signal."""
    def __init__(self, **kwargs):
        self.settings = kwargs
        self.events = []
        self.chunks = []
        self.deleted = False

    def sfload(self, path):
        return FAKE_SOUNDFONT_ID

    def program_select(self, *args):
        return SYNTH_SUCCESS

    def noteon(self, *args):
        self.events.append(("on", *args))

    def noteoff(self, *args):
        self.events.append(("off", *args))

    def get_samples(self, frames):
        self.chunks.append(frames)
        return np.tile(np.array([LEFT_SAMPLE, RIGHT_SAMPLE], dtype=np.int16), frames)

    def delete(self):
        self.deleted = True


def test_incremental_render_and_cleanup(tmp_path, monkeypatch):
    synth = FakeSynth()
    monkeypatch.setattr(renderer, "load_fluidsynth", lambda: (SimpleNamespace(Synth=lambda **kw: synth), None))
    monkeypatch.setattr(renderer, "longitude", lambda jd, body: STATIC_LONGITUDE)
    sf = tmp_path / "fake.sf2"
    sf.touch()
    output = renderer.render(sf, tmp_path / "out.wav", renderer.RenderConfig(duration=PARTIAL_DURATION))
    assert synth.chunks == [FULL_CHUNK_FRAMES, FULL_CHUNK_FRAMES, FINAL_CHUNK_FRAMES]
    assert len([event for event in synth.events if event[EVENT_KIND_INDEX] == "on"]) == EXPECTED_PLANET_COUNT
    assert synth.deleted
    with wave.open(str(output)) as wav:
        assert (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(), wav.getnframes()) == (
            EXPECTED_CHANNELS, EXPECTED_SAMPLE_BYTES, EXPECTED_SAMPLE_RATE, EXPECTED_PARTIAL_FRAMES)
        assert np.frombuffer(wav.readframes(SINGLE_FRAME), dtype="<i2").tolist() == [LEFT_SAMPLE, RIGHT_SAMPLE]


def test_cleanup_on_failure(tmp_path, monkeypatch):
    synth = FakeSynth()
    def fail(frames):
        raise RuntimeError("sample failure")
    synth.get_samples = fail
    monkeypatch.setattr(renderer, "load_fluidsynth", lambda: (SimpleNamespace(Synth=lambda **kw: synth), None))
    sf = tmp_path / "fake.sf2"
    sf.touch()
    with pytest.raises(RuntimeError, match="sample failure"):
        renderer.render(sf, tmp_path / "out.wav")
    assert synth.deleted


def test_render_note_changes_follow_astronomical_time(tmp_path, monkeypatch):
    synth = FakeSynth()
    monkeypatch.setattr(renderer, "load_fluidsynth", lambda: (SimpleNamespace(Synth=lambda **kw: synth), None))
    dates = []
    start = renderer.datetime_to_jd(renderer.RenderConfig.start)
    def position(jd, body):
        dates.append(jd)
        return PRE_CROSSING_LONGITUDE if jd == start else POST_CROSSING_LONGITUDE
    monkeypatch.setattr(renderer, "longitude", position)
    sf = tmp_path / "fake.sf2"
    sf.touch()
    renderer.render(sf, tmp_path / "out.wav", renderer.RenderConfig(duration=TRANSITION_DURATION))
    assert dates[SECOND_UPDATE_INDEX] == pytest.approx(
        start + EXPECTED_UPDATE_INTERVAL / TRANSITION_DURATION * EXPECTED_YEARS * EXPECTED_DAYS_PER_YEAR)
    assert synth.events[SECOND_UPDATE_INDEX:FIRST_CHANGE_END_INDEX] == [
        ("off", MERCURY_CHANNEL, MERCURY_BASE_NOTE),
        ("on", MERCURY_CHANNEL, MERCURY_NEXT_NOTE, MERCURY_VELOCITY)]
    assert len([event for event in synth.events if event[EVENT_KIND_INDEX] == "on"]) == EXPECTED_INITIAL_AND_CHANGED_NOTES


def test_offline_smoke(tmp_path):
    soundfont = os.environ.get("SOUNDFONT") or settings.SOUNDFONT
    if not soundfont or not Path(soundfont).is_file():
        pytest.skip("Set SOUNDFONT in settings.py or the environment for native smoke testing")
    try:
        _, handle = renderer.load_fluidsynth()
    except RuntimeError as exc:
        pytest.skip(str(exc))
    else:
        if handle is not None:
            handle.close()
    output = renderer.render(soundfont, tmp_path / "smoke.wav", renderer.RenderConfig(duration=SMOKE_DURATION))
    with wave.open(str(output)) as wav:
        assert wav.getnframes() == round(SMOKE_DURATION * EXPECTED_SAMPLE_RATE)
        assert np.any(np.frombuffer(wav.readframes(wav.getnframes()), dtype="<i2"))


def test_disabled_planets_are_not_calculated_or_played(tmp_path, monkeypatch):
    synth = FakeSynth()
    monkeypatch.setattr(renderer, "load_fluidsynth", lambda: (SimpleNamespace(Synth=lambda **kw: synth), None))
    active = settings.PLANETS[FIRST_PLANET_INDEX]
    disabled = tuple(replace(planet, enabled=False) for planet in settings.PLANETS if planet != active)
    calculated_bodies = []
    def position(jd, body):
        calculated_bodies.append(body)
        return POST_CROSSING_LONGITUDE
    monkeypatch.setattr(renderer, "longitude", position)
    sf = tmp_path / "fake.sf2"
    sf.touch()
    config = renderer.RenderConfig(duration=SMOKE_DURATION, planets=(active, *disabled), preset="major")
    renderer.render(sf, tmp_path / "out.wav", config)
    assert set(calculated_bodies) == {active.body}
    assert synth.events == [("on", active.channel, EXPECTED_MAJOR_MERCURY_NOTE, active.velocity),
                            ("off", active.channel, EXPECTED_MAJOR_MERCURY_NOTE)]


@pytest.mark.parametrize("changes", (
    {"velocity": INVALID_VELOCITY}, {"channel": INVALID_CHANNEL},
    {"base_note": OUT_OF_RANGE_NOTE}, {"instrument": "Imaginary instrument"},
))
def test_invalid_voice_configuration(changes):
    planet = replace(settings.PLANETS[FIRST_PLANET_INDEX], **changes)
    with pytest.raises(ValueError):
        renderer.RenderConfig(planets=(planet,))


def test_duplicate_enabled_channels_are_rejected():
    planet = settings.PLANETS[FIRST_PLANET_INDEX]
    duplicate = replace(planet, name="Duplicate")
    with pytest.raises(ValueError, match="unique MIDI channels"):
        renderer.RenderConfig(planets=(planet, duplicate))
