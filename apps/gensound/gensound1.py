"""Live stereo tones: preserve phase when the frequency changes."""
from forbantearny.audio import stereo_tone, pan_stereo, play_chunks

SAMPLE_RATE = 44100
CHUNK = 1024
# seconds, left Hz, right Hz, balance
STAGES = [(3, 400, 404, .5), (3, 300, 305, .5), (2, 300, 305, 0), (2, 300, 305, 1)]


def blocks(stages=STAGES, sample_rate=SAMPLE_RATE, chunk=CHUNK):
    phase = (0., 0.)
    for seconds, left, right, balance in stages:
        remaining = round(seconds * sample_rate)
        while remaining > 0:
            frames = min(chunk, remaining)
            samples, phase = stereo_tone(frames, sample_rate, (left, right), phase)
            yield pan_stereo(samples, balance)
            remaining -= frames


if __name__ == '__main__':
    play_chunks(blocks(), SAMPLE_RATE)
