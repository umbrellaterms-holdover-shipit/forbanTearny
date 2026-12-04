import time
import fluidsynth
from planetary_harmony.instruments import GM_INSTRUMENT_NAMES, instrument_program
from planetary_harmony.constants import MIDI_MAX_NOTE, MIDI_MIN_NOTE
import random

synth = fluidsynth.Synth()
synth.start(device="dsound")  # Use "coreaudio" for macOS or "dsound" for Windows

chords = {
    "A": [60, 64, 67],
    "B": [9, 107, 41],
    "C": [9, 3, 78],
    "D": [62, 71, 62],
    "E": [87, 52, 120]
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
synth.program_select(0, sfid, 0, instrument_program("violin"))  # Select the first preset of the soundfont

chord_on("A")
time.sleep(1) 
chord_off("A")

chord_on("C")
time.sleep(1.2)
chord_off("C")

chord_on("A", velocity=50)
time.sleep(1.7) 
chord_off("A")

chord_on("A", velocity=100)
time.sleep(0.7) 
chord_off("A")

chord_on("C")
time.sleep(1.3)
chord_off("C")

chord_on("A")
time.sleep(1.2) 
chord_off("A")

chord_on("C")
time.sleep(0.3)
chord_off("C")

time.sleep(.3)

chord_on("C")
time.sleep(2.3)
chord_off("C")

chord_on("A")
time.sleep(2.2) 
chord_off("A")


synth.delete()  # Clean up the synthesizer