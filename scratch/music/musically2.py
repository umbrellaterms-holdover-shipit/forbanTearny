if __package__:
    from .music_engine import play
else:
    from music_engine import play


# MIDI notes
C3 = 48
F3 = 53
G3 = 55
A3 = 57

C4 = 60
D4 = 62
E4 = 64
F4 = 65
G4 = 67
A4 = 69


def build_song(music, scheduler):
    # Piano melody
    music.instrument(0, program=56, channel=0)

    # Acoustic bass
    music.instrument(0, program=19, channel=1)

    melody = [
        (54, 1), (52, 1), (44, 1), (73, 1),
        (A4, 1), (A4, 1), (G4, 2),

        (F4, 1), (F4, 1), (A4, 1), (E4, 1),
        (D4, 1), (D4, 1), (C4, 2),

        (G4, 1), (G4, 1), (C4, 1), (F4, 1),
        (E4, 1), (E4, 1), (D4, 2),

        (G4, 1), (61, 1), (C4, 1), (F4, 1),
        (E4, 1), (E4, 1), (D4, 2),

        (32, 1), (C4, 1), (G4, 1), (G4, 1),
        (A4, 1), (A4, 1), (G4, 2),

        (14, 1), (F4, 1), (22, 1), (E4, 1),
        (D4, 1), (21, 1), (C4, 2),
    ]

    beat = 0

    for note, duration in melody:
        music.note(
            start=beat,
            note=note,
            duration=duration * 0.9,
            velocity=100,
            channel=0,
        )
        beat += duration

    # One bass note per half-measure.
    bass = [
        C3, G3,
        F3, C3,
        G3, G3,
        G3, G3,
        C3, G3,
        F3, C3,
    ]

    for i, note in enumerate(bass):
        music.note(
            start=i * 4,
            note=note,
            duration=3.5,
            velocity=65,
            channel=1,
        )

    music.stop(beat + 1)


play(build_song, bpm=240)