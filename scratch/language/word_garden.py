"""Grow invented spellings by choosing which ones are pronounceable."""
import json
from pathlib import Path
import random
import uuid

from forbantearny.config import resource_path
from forbantearny.language import seed_words, word_model, propose_word

# Configuration
SEED_TEXT = '''river running ripple rain shimmer shelter shadow meadow
    willow window wander winter winding wonder silver silence lantern
    lanterns forest flower floor flowing flourish garden guardian grain
    stranger strange strength string stream stone storm thorn thunder
    quiet queen query queer choir air earth ocean water weather feather
    treasure measure pleasure creature creaturely dream dreaming dragon
    branch bridge bright breath breathing whisper whistler whistling
    charm charming chair cheese cherry cheerful shore shell sheltered'''
ORDER = 2
BOOST = 4
MIN_LENGTH = 4
MAX_LENGTH = 12
RANDOM_SEED = None
RECORD_SECONDS = 2.5
OUTPUT = None  # Default: configured runtime directory / word-garden


def load_feedback(directory):
    path = Path(directory) / 'feedback.jsonl'
    if not path.exists():
        return []
    # Fail on damaged data rather than silently forgetting prior feedback.
    entries = [json.loads(line) for line in path.read_text(encoding='utf-8').splitlines() if line.strip()]
    for entry in entries:
        if type(entry['accepted']) is not bool or not isinstance(entry['word'], str):
            raise ValueError('Invalid feedback entry')
    return entries


def save_feedback(directory, word, accepted, audio=None):
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    entry = {'word': word, 'accepted': accepted, 'recording': None}
    if audio is not None:
        from forbantearny.audio import write_wav
        filename = f'{uuid.uuid4().hex}.wav'
        write_wav(directory / filename, *audio)
        entry['recording'] = filename
    with (directory / 'feedback.jsonl').open('a', encoding='utf-8') as f:
        f.write(json.dumps(entry) + '\n')
    return entry


def main(*, directory=None, input_fn=input, output_fn=print, rng=None, recorder=None):
    directory = Path(directory if directory is not None else (OUTPUT or resource_path('runtime') / 'word-garden'))
    rng = random.Random(RANDOM_SEED) if rng is None else rng
    seeds = seed_words(SEED_TEXT)
    entries = load_feedback(directory)
    output_fn(f'Loaded {len(entries)} previous decisions. Recordings stay local.')
    output_fn('Enter = accept; r = record and accept; s = skip/reject; q = quit.')
    while True:
        feedback = [(e['word'], e['accepted']) for e in entries]
        model = word_model(seeds, feedback, order=ORDER, boost=BOOST)
        word = propose_word(model, rng=rng, min_length=MIN_LENGTH, max_length=MAX_LENGTH,
                            exclude=set(seeds) | {e['word'] for e in entries})
        if word is None:
            output_fn('No new candidate found. Try a larger seed corpus or smaller ORDER.')
            return
        while True:
            try:
                choice = input_fn(f'\n{word.upper()} > ').strip().lower()
            except (EOFError, KeyboardInterrupt):
                return
            if choice == 'q':
                return
            if choice in ('', 's', 'r'):
                break
            output_fn('Use Enter, r, s or q.')
        audio = None
        if choice == 'r':
            if recorder is None:
                from forbantearny.audio import record
                recorder = record
            output_fn('Speak now.')
            try:
                audio = recorder(seconds=RECORD_SECONDS)
            except Exception as exc:
                output_fn(f'Recording failed; no feedback saved: {exc}')
                continue
        entry = save_feedback(directory, word, choice != 's', audio)
        entries.append(entry)
        output_fn(f"{'Accepted' if entry['accepted'] else 'Skipped'}; {len(entries)} decisions saved.")


if __name__ == '__main__':
    main()
