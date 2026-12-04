"""Repeat recognized phrases with the original Windows system voice."""
import time
from forbantearny.config import resource_path

RATE = 100
VOICE = 'ZIRA'


def main():
    import pyttsx3
    engine = pyttsx3.init('sapi5')
    engine.setProperty('rate', RATE)
    for voice in engine.getProperty('voices'):
        if VOICE in voice.id:
            engine.setProperty('voice', voice.id)
            break
    path = resource_path('runtime') / 'heard.txt'
    while True:
        try:
            lines = path.read_text(encoding='utf-8').splitlines()
        except FileNotFoundError:
            lines = []
        if not lines:
            time.sleep(.25)
            continue
        for line in lines:
            engine.say(line)
        engine.runAndWait()


if __name__ == '__main__':
    main()
