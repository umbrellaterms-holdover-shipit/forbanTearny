"""Scripted oscillator choreography: pan, add a voice, then crossfade."""
import numpy as np
from forbantearny.audio import mix_tones, play_chunks, write_wav

SAMPLE_RATE = 44100
CHUNK = 1024
STEP_SECONDS = .1
DUMP = True
OUTPUT = 'operator_session.wav'


def stages():
    targets = {'one': (398., .1, 0.), 'two': (402., .9, .3)}
    for step in range(30):
        yield STEP_SECONDS, dict(targets)
        targets['two'] = (402., .9 - step * .02, .3)
    targets['three'] = (400., .5, 0.)
    for step in range(20):
        yield STEP_SECONDS, dict(targets)
        targets['three'] = (400., .5, step * .015)
    for step in range(30):
        yield STEP_SECONDS, dict(targets)
        targets['two'] = (402., .32, max(0., .3 - (step + 1) * .01))
        targets['one'] = (398., .1, min(.3, (step + 1) * .01))
    yield 1., dict(targets)


def blocks(rate=SAMPLE_RATE, chunk=CHUNK):
    state = {}
    for seconds, targets in stages():
        remaining = round(seconds * rate)
        while remaining:
            size = min(chunk, remaining)
            block, state = mix_tones(size, rate, targets, state)
            yield block
            remaining -= size


def main():
    recorded = []

    def stream():
        for block in blocks(SAMPLE_RATE, CHUNK):
            if DUMP:
                recorded.append(block)
            yield block

    try:
        play_chunks(stream(), SAMPLE_RATE)
    except KeyboardInterrupt:
        pass
    if recorded:
        write_wav(OUTPUT, np.concatenate(recorded), SAMPLE_RATE)
        print(f'Saved generated session: {OUTPUT} (not a seamless loop)')


if __name__ == '__main__':
    main()
