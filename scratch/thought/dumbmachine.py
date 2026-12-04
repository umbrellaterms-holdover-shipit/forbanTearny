from forbantearny.config import resource_path
import json
import random
from pathlib import Path


# ============================================================
# CONFIG
# ============================================================

LANGUAGE_DATA_DIR = (resource_path('data') / 'language_data')

WORDLISTS_PATH = LANGUAGE_DATA_DIR / "wordlists.json"
GRAMMARS_PATH = LANGUAGE_DATA_DIR / "grammars.json"

OUTPUT_PATH = (resource_path('data') / 'dumbmachinetextblock.txt')

N_SENTENCES = 300


# ============================================================
# LOAD DATA
# ============================================================

def load_language_data():
    with WORDLISTS_PATH.open("r", encoding="utf-8") as f:
        wordlists = json.load(f)

    with GRAMMARS_PATH.open("r", encoding="utf-8") as f:
        grammars = json.load(f)

    return wordlists, grammars


# ============================================================
# GENERATION
# ============================================================

def generate_sentence(wordlists, grammars):
    grammar = random.choice(grammars)

    pieces = []

    for item in grammar:
        # POS slot
        if item in wordlists:
            words = wordlists[item]

            if not words:
                continue

            pieces.append(random.choice(words))

        # Literal punctuation copied from grammar
        else:
            pieces.append(item)

    return format_sentence(pieces)


def format_sentence(pieces):
    text = ""

    no_space_before = {
        ".", ",", "!", "?", ";", ":",
        ")", "]", "}",
        "'", "’",
    }

    no_space_after = {
        "(", "[", "{",
    }

    for piece in pieces:
        if not text:
            text = piece

        elif piece in no_space_before:
            text += piece

        elif text[-1] in no_space_after:
            text += piece

        else:
            text += " " + piece

    # Crude sentence capitalization.
    if text:
        text = text[0].upper() + text[1:]

    return text


def generate_text_block(wordlists, grammars, n_sentences):
    paragraphs = []
    current_paragraph = []
    target_length = random.randint(3, 7)

    for _ in range(n_sentences):
        sentence = generate_sentence(wordlists, grammars)

        if sentence:
            current_paragraph.append(sentence)

        if len(current_paragraph) >= target_length:
            paragraphs.append(" ".join(current_paragraph))
            current_paragraph = []
            target_length = random.randint(3, 7)

    if current_paragraph:
        paragraphs.append(" ".join(current_paragraph))

    return "\n\n".join(paragraphs)


# ============================================================
# MAIN
# ============================================================

def main():
    wordlists, grammars = load_language_data()

    print(f"Loaded {len(grammars):,} grammar instances.")
    print(
        f"Loaded {sum(len(words) for words in wordlists.values()):,} "
        "POS word memberships."
    )

    text = generate_text_block(
        wordlists,
        grammars,
        N_SENTENCES,
    )

    OUTPUT_PATH.write_text(
        text,
        encoding="utf-8",
    )

    print()
    print(f"Generated {N_SENTENCES:,} sentences.")
    print(f"Wrote: {OUTPUT_PATH}")


if __name__ == "__main__":
    main()