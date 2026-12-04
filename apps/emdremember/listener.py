"""Recognize the recorder's mono PCM16 stream and append completed phrases."""
from forbantearny.config import resource_path
from forbantearny.ipc import FileChannel
from forbantearny.speech import open_vosk, feed_vosk, finish_vosk

CHANNEL = 'emdremember-v1'
FRAMES = 2048


def listen(channel, recognizer, output):
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open('a', encoding='utf-8') as log:
        while True:
            block = channel.read()
            end = not block.data
            text = finish_vosk(recognizer) if end else feed_vosk(recognizer, block.data)
            if text:
                print(text)
                log.write(text + '\n')
                log.flush()
            block.ack()
            if end:
                break


def main():
    channel = FileChannel(CHANNEL, slots=1, block_size=FRAMES * 2)
    listen(channel, open_vosk(), resource_path('runtime') / 'heard.txt')


if __name__ == '__main__':
    main()
