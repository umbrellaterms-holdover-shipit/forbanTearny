import time
import fluidsynth
from planetary_harmony.instruments import GM_INSTRUMENT_NAMES
from planetary_harmony.constants import MIDI_MAX_NOTE, MIDI_MIN_NOTE
import random

synth = fluidsynth.Synth()
synth.start()  # Use "coreaudio" for macOS or "dsound" for Windows

instrument_number = random.randint(0, 127)
print("Playing the:", GM_INSTRUMENT_NAMES[instrument_number], ':', instrument_number)

chords = {
    "A": [60, 64, 67],
    "B": [9, 107, 41, 39, 45],
    "C": [9, 3, 78, 13, 55],
    "D": [62, 71, 62, 79, 118],
    "E": [87, 52, 120, 87, 106]
}

def notes_on(notes, velocity=100, channel=0):
    for note in notes:
        synth.noteon(channel, note, velocity)

def notes_off(notes, channel=0):
    for note in notes:
        synth.noteoff(channel, note)

def chord_on(chord, velocity=100, channel=0):
    notes = chords[chord]
    notes_on(notes, velocity, channel)

def chord_off(chord, channel=0):
    notes = chords[chord]
    notes_off(notes, channel)

sfid = synth.sfload("C:/SoundFonts/GeneralUser-GS/GeneralUser-GS.sf2")
synth.program_select(0, sfid, 0, instrument_number)  # Select the first preset of the soundfont

notes = [random.randint(MIDI_MIN_NOTE, MIDI_MAX_NOTE) for _ in range(1, 6)]
print(notes)

notes_on(notes)

time.sleep(2)  # Hold the chord for 2 seconds

notes_off(notes)

synth.delete()  # Clean up the synthesizer