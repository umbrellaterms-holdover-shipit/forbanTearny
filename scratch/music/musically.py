import time
import fluidsynth

synth = fluidsynth.Synth()
synth.start()  # Use "coreaudio" for macOS or "dsound" for Windows

sfid = synth.sfload("C:/SoundFonts/GeneralUser-GS/GeneralUser-GS.sf2")
synth.program_select(0, sfid, 0, 0)  # Select the first preset of the soundfont

# C Major Chord
for note in [60, 64, 67]:  # MIDI note numbers for C4, E4, G4
    synth.noteon(0, note, 100)  # Channel 0, note number, velocity

time.sleep(2)  # Hold the chord for 2 seconds

for note in [60, 64, 67]:
    synth.noteoff(0, note)  # Turn off the notes

synth.delete()  # Clean up the synthesizer