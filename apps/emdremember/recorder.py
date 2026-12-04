"""Continuously capture mono PCM16 and publish complete blocks to the listener."""
from contextlib import closing
from forbantearny.audio import record_chunks, pcm16
from forbantearny.ipc import FileChannel

CHANNEL = 'emdremember-v1'
RATE = 16000
FRAMES = 2048
DEVICE = None
TIMEOUT = 2


def main():
    channel = FileChannel(CHANNEL, slots=1, block_size=FRAMES * 2)
    print('Recording. Ctrl+C to stop.')
    try:
        with closing(record_chunks(FRAMES, RATE, device=DEVICE)) as chunks:
            for samples, _ in chunks:
                channel.write(pcm16(samples).tobytes(), timeout=TIMEOUT)
    except KeyboardInterrupt:
        channel.write(b'', timeout=TIMEOUT)


if __name__ == '__main__':
    main()
