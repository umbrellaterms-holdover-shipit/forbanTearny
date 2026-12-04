"""Send a generated audio block through the filesystem and transform it.

No microphone, models or network needed; optional playback is off by default.
"""
from tempfile import TemporaryDirectory
import numpy as np
from forbantearny.audio import wav_bytes, from_wav_bytes, write_wav, gain, to_mono, play
from forbantearny.config import resource_path
from forbantearny.ipc import FileChannel

# Change these settings and rerun.
SAMPLE_RATE = 22050
SECONDS = 0.5
FREQUENCIES = (440, 660)
GAIN = 0.35
PLAY = False
OUTPUT = None  # Default: var/audio-demo

if __name__ == '__main__':
    from pathlib import Path
    out = Path(OUTPUT) if OUTPUT is not None else resource_path('runtime') / 'audio-demo'
    t = np.arange(round(SECONDS * SAMPLE_RATE)) / SAMPLE_RATE
    samples = (0.7 * np.sin(2 * np.pi * t[:, None] * FREQUENCIES)).astype(np.float32)
    packet = wav_bytes(samples, SAMPLE_RATE)
    with TemporaryDirectory() as root:
        channel = FileChannel('audio', root=root, slots=2, block_size=len(packet))
        channel.write(packet, timeout=1)
        block = channel.read(timeout=1)
        received, rate = from_wav_bytes(block.data)
        original = write_wav(out / 'original.wav', received, rate)
        result, rate = gain(*to_mono(received, rate), factor=GAIN)
        transformed = write_wav(out / 'transformed.wav', result, rate)
        block.ack()
    print(f'Transported {len(packet)} bytes; {len(received)} frames at {rate} Hz')
    print(f'Original shape {received.shape}; transformed shape {result.shape}')
    print(original)
    print(transformed)
    if PLAY:
        play(received, rate)
        play(result, rate)
