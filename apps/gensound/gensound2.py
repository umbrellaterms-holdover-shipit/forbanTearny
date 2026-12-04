"""Compare cached seamless loop playback with live tone generation."""
import numpy as np
from forbantearny.audio import loop_tone, pan_stereo, play_chunks

SAMPLE_RATE = 44100
CHUNK = 1024
LOOP_SECONDS = 60
FREQUENCIES = (400., 404.)
STAGES = [(3, .5), (3, .1), (4, .9)]


def blocks(buffer, stages=STAGES, sample_rate=SAMPLE_RATE, chunk=CHUNK):
    offset = 0
    for seconds, balance in stages:
        remaining = round(seconds * sample_rate)
        while remaining > 0:
            frames = min(chunk, remaining)
            indices = (offset + np.arange(frames)) % len(buffer)
            yield pan_stereo(buffer[indices], balance)
            offset = (offset + frames) % len(buffer)
            remaining -= frames


if __name__ == '__main__':
    buffer = loop_tone(round(LOOP_SECONDS * SAMPLE_RATE), SAMPLE_RATE, FREQUENCIES)
    play_chunks(blocks(buffer), SAMPLE_RATE)
