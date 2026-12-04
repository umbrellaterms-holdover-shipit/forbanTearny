"""Incremental, offline stereo PCM rendering without an audio driver."""

from dataclasses import dataclass
from datetime import datetime
import importlib
import math
import os
from pathlib import Path
import wave

import numpy as np

from .astronomy import datetime_to_jd, julian_date_at, longitude
from .music import midi_note, note_transition, note_name_to_midi, preset_offsets
from .instruments import instrument_program
from . import settings
from .constants import (
    FLUID_OK, GM_MELODIC_BANK, STEREO_CHANNELS, PCM_SAMPLE_BYTES, PCM_DTYPE,
    MIN_AUDIO_FRAMES, INITIAL_FRAME, INITIAL_STEP, STEP_INCREMENT,
    MIN_POSITIVE_SETTING, MIN_GAIN, MIDI_MIN_CHANNEL, MIDI_MAX_CHANNEL,
    MIDI_PERCUSSION_CHANNEL, MIDI_MIN_VELOCITY, MIDI_MAX_VELOCITY,
    MIDI_MIN_NOTE, MIDI_MAX_NOTE,
)


@dataclass(frozen=True)
class RenderConfig:
    """Snapshot one experiment so its settings stay fixed during a recording."""
    start: datetime = settings.START
    years: float = settings.YEARS
    duration: float = settings.DURATION
    sample_rate: int = settings.SAMPLE_RATE
    gain: float = settings.GAIN
    update_interval: float = settings.UPDATE_INTERVAL
    polyphony: int = settings.POLYPHONY
    reverb: bool = settings.REVERB
    preset: str = settings.PRESET
    planets: tuple[settings.Planet, ...] = settings.PLANETS

    def __post_init__(self):
        # Validate everything before opening the output or allocating native audio.
        datetime_to_jd(self.start)
        for name in ("years", "duration", "gain", "update_interval"):
            if not math.isfinite(getattr(self, name)):
                raise ValueError(f"{name} must be finite")
        if self.duration <= MIN_POSITIVE_SETTING or self.update_interval <= MIN_POSITIVE_SETTING:
            raise ValueError("Duration and update interval must be positive")
        if (type(self.sample_rate) is not int or type(self.polyphony) is not int
                or self.sample_rate <= MIN_POSITIVE_SETTING
                or self.polyphony <= MIN_POSITIVE_SETTING or self.gain < MIN_GAIN):
            raise ValueError("Sample rate/polyphony must be positive and gain nonnegative")
        if round(self.duration * self.sample_rate) < MIN_AUDIO_FRAMES:
            raise ValueError("Duration must represent at least one audio frame")
        if self.update_interval * self.sample_rate < MIN_AUDIO_FRAMES:
            raise ValueError("Update interval must represent at least one audio frame")
        offsets = preset_offsets(self.preset)
        channels = set()
        for planet in self.planets:
            # Disabled voices do not need valid synth/astronomy settings.
            if not planet.enabled:
                continue
            if (type(planet.channel) is not int
                    or not MIDI_MIN_CHANNEL <= planet.channel <= MIDI_MAX_CHANNEL
                    or planet.channel == MIDI_PERCUSSION_CHANNEL):
                raise ValueError(f"{planet.name}: choose a melodic MIDI channel (0–15 except 9)")
            if planet.channel in channels:
                raise ValueError(f"{planet.name}: enabled planets must use unique MIDI channels")
            channels.add(planet.channel)
            if (type(planet.velocity) is not int
                    or not MIDI_MIN_VELOCITY <= planet.velocity <= MIDI_MAX_VELOCITY):
                raise ValueError(f"{planet.name}: velocity must be in 1–127")
            base = note_name_to_midi(planet.base_note)
            if any(not MIDI_MIN_NOTE <= base + offset <= MIDI_MAX_NOTE for offset in offsets):
                raise ValueError(f"{planet.name}: base note and preset exceed MIDI note range")
            instrument_program(planet.instrument)


def load_fluidsynth():
    """Keep the DLL directory handle alive throughout import and synthesis."""
    handle = None
    try:
        directory = os.environ.get("FLUIDSYNTH_DLL_DIR")
        if directory and hasattr(os, "add_dll_directory"):
            # Keep the handle open until synthesis ends so dependent DLLs resolve.
            handle = os.add_dll_directory(directory)
        return importlib.import_module("fluidsynth"), handle
    except (ImportError, OSError, RuntimeError) as exc:
        if handle is not None:
            handle.close()
        raise RuntimeError(
            "Cannot load FluidSynth. Install pyfluidsynth and the native FluidSynth "
            "shared library with matching Python architecture. On Windows, put its "
            "DLL directory on PATH and set FLUIDSYNTH_DLL_DIR to that directory. "
            f"Details: {exc}"
        ) from exc


def render(soundfont: str | Path, output: str | Path,
           config: RenderConfig | None = None) -> Path:
    """Stream exact-length PCM chunks; never start a real-time audio driver."""
    # Delay validation until invocation: importing the CLI (including instrument
    # listing) should work even while an experiment's configuration is incomplete.
    if config is None:
        config = RenderConfig()
    soundfont, output = Path(soundfont), Path(output)
    if not soundfont.is_file():
        raise ValueError(f"SoundFont does not exist: {soundfont}")
    if soundfont.suffix.lower() != ".sf2":
        raise ValueError("SoundFont must be a General MIDI .sf2 file")
    if soundfont.resolve() == output.resolve():
        raise ValueError("Output must differ from the SoundFont")
    # Resolve musical names once, outside the repeated sky-update loop.
    offsets = preset_offsets(config.preset)
    voices = tuple((planet, note_name_to_midi(planet.base_note),
                    instrument_program(planet.instrument))
                   for planet in config.planets if planet.enabled)
    module, dll_handle = load_fluidsynth()
    synth = None
    try:
        synth = module.Synth(gain=config.gain, samplerate=config.sample_rate,
                             **{"synth.reverb.active": int(config.reverb),
                                "synth.polyphony": config.polyphony})
        sfid = synth.sfload(str(soundfont.resolve()))
        if sfid < FLUID_OK:
            raise RuntimeError(f"FluidSynth could not load SoundFont: {soundfont}")
        for planet, base_note, program in voices:
            if synth.program_select(planet.channel, sfid, GM_MELODIC_BANK, program) < FLUID_OK:
                raise RuntimeError(f"SoundFont lacks GM program for {planet.name}")
        start_jd = datetime_to_jd(config.start)
        total = round(config.duration * config.sample_rate)
        last_notes = {}
        with wave.open(str(output), "wb") as wav:
            wav.setnchannels(STEREO_CHANNELS)
            wav.setsampwidth(PCM_SAMPLE_BYTES)
            wav.setframerate(config.sample_rate)
            frame, step = INITIAL_FRAME, INITIAL_STEP
            while frame < total:
                # Use actual audio frame time for a linear mapping without drift.
                jd = julian_date_at(start_jd, frame / config.sample_rate,
                                    config.duration, config.years)
                for planet, base_note, program in voices:
                    note = midi_note(longitude(jd, planet.body), base_note, offsets)
                    # Unchanged mapped notes sustain, even across sign boundaries
                    # when an experimental table repeats a pitch.
                    for event, pitch in note_transition(last_notes.get(planet.channel), note):
                        if event == "off":
                            synth.noteoff(planet.channel, pitch)
                        else:
                            synth.noteon(planet.channel, pitch, planet.velocity)
                    last_notes[planet.channel] = note
                step += STEP_INCREMENT
                # Round absolute boundaries; the final block may be shorter.
                end = min(total, round(step * config.update_interval * config.sample_rate))
                samples = np.asarray(synth.get_samples(end - frame))
                if samples.size != (end - frame) * STEREO_CHANNELS:
                    raise RuntimeError("FluidSynth returned an unexpected sample count")
                # FluidSynth interleaves L/R samples. WAV requires little endian.
                wav.writeframesraw(samples.astype(PCM_DTYPE, copy=False).tobytes())
                frame = end
            for channel, note in last_notes.items():
                synth.noteoff(channel, note)
        return output
    finally:
        # Release native resources even if synthesis, astronomy, or file I/O fails.
        try:
            if synth is not None:
                synth.delete()
        finally:
            if dll_handle is not None:
                dll_handle.close()
