from forbantearny.config import resource_path
import json
import random
import re
import zipfile
from collections import defaultdict
from pathlib import Path

import spacy


# ============================================================
# CONFIG
# ============================================================

WORDLIST_PATH = (resource_path('data') / 'wordlist.txt')
CONVERSATION_ZIP_PATH = (resource_path('data') / 'indexed_conversations_9_22_26.zip')

OUTPUT_DIR = (resource_path('data') / 'language_data')

SPACY_MODEL = "en_core_web_lg"

# Which conversation roles should contribute grammar/vocabulary?
INCLUDE_ROLES = {"user", "assistant"}

# Ignore things that aren't remotely word-like.
# Apostrophes and hyphens inside words are allowed.
WORD_RE = re.compile(r"^[A-Za-z]+(?:['’-][A-Za-z]+)*$")

# Keep these POS categories in the lexical wordlists.
# Punctuation is represented directly in grammar patterns instead.
LEXICAL_POS = {
    "ADJ",
    "ADP",
    "ADV",
    "AUX",
    "CCONJ",
    "DET",
    "INTJ",
    "NOUN",
    "NUM",
    "PART",
    "PRON",
    "PROPN",
    "SCONJ",
    "VERB",
}

# Don't bother storing grammar fragments shorter than this.
MIN_GRAMMAR_LENGTH = 2

# Avoid enormous garbage "sentences" caused by weird formatting/code/etc.
MAX_GRAMMAR_LENGTH = 50


# ============================================================
# HELPERS
# ============================================================

def normalize_word(word):
    """
    Normalize lexical entries so 'House' and 'house' become the same item.

    Proper capitalization can be reconstructed later if desired.
    """
    return word.lower().replace("’", "'")


def is_word(token_text):
    return bool(WORD_RE.match(token_text))


def find_messages_jsonl(zip_file):
    """
    Find canonical_corpus/messages.jsonl regardless of the archive's
    outer directory name.
    """
    matches = [
        name
        for name in zip_file.namelist()
        if name.endswith("/canonical_corpus/messages.jsonl")
        or name == "canonical_corpus/messages.jsonl"
    ]

    if not matches:
        raise FileNotFoundError(
            "Could not find canonical_corpus/messages.jsonl in archive."
        )

    if len(matches) > 1:
        print("WARNING: Multiple messages.jsonl files found. Using:")
        print(matches[0])

    return matches[0]


# ============================================================
# LOAD INITIAL WORDLIST
# ============================================================

def load_base_vocabulary(path):
    vocabulary = set()

    with path.open("r", encoding="utf-8") as f:
        for line in f:
            word = normalize_word(line.strip())

            if word and is_word(word):
                vocabulary.add(word)

    return vocabulary


# ============================================================
# PROCESS CONVERSATIONS
# ============================================================

def process_conversations(nlp, zip_path, vocabulary):
    """
    Returns:

        observed_pos:
            word -> set of POS tags observed in conversation

        grammar_pool:
            list of grammar patterns, WITH DUPLICATES.
            Duplicate patterns automatically preserve their empirical
            frequency when sampled with random.choice().
    """

    observed_pos = defaultdict(set)
    grammar_pool = []

    with zipfile.ZipFile(zip_path, "r") as z:
        messages_path = find_messages_jsonl(z)

        print(f"Reading: {messages_path}")

        with z.open(messages_path) as raw_file:
            texts = []

            for raw_line in raw_file:
                record = json.loads(raw_line.decode("utf-8"))

                if record.get("role") not in INCLUDE_ROLES:
                    continue

                text = record.get("text", "")

                if text.strip():
                    texts.append(text)

        print(f"Loaded {len(texts):,} messages.")
        print("Running spaCy...")

        # nlp.pipe is dramatically faster than calling nlp(text)
        # over and over.
        for doc_number, doc in enumerate(
            nlp.pipe(texts, batch_size=32),
            start=1,
        ):
            for sentence in doc.sents:
                grammar = []

                for token in sentence:
                    # ------------------------------------------
                    # PUNCTUATION
                    # ------------------------------------------

                    ALLOWED_PUNCTUATION = {
                        ".",
                        ",",
                        "!",
                        "?",
                        ";",
                        ":",
                        "(",
                        ")",
                    }

                    if token.is_punct:
                        if token.text in ALLOWED_PUNCTUATION:
                            grammar.append(token.text)
                        continue

                    # ------------------------------------------
                    # WORDS
                    # ------------------------------------------

                    if not is_word(token.text):
                        continue

                    word = normalize_word(token.text)
                    pos = token.pos_

                    vocabulary.add(word)

                    if pos in LEXICAL_POS:
                        observed_pos[word].add(pos)
                        grammar.append(pos)

                if MIN_GRAMMAR_LENGTH <= len(grammar) <= MAX_GRAMMAR_LENGTH:
                    grammar_pool.append(grammar)

            if doc_number % 1000 == 0:
                print(f"  processed {doc_number:,} messages")
                #break

    return observed_pos, grammar_pool


# ============================================================
# CLASSIFY WORDLIST-ONLY WORDS
# ============================================================

def classify_unseen_words(nlp, vocabulary, observed_pos):
    """
    Some words from wordlist.txt may never occur in the conversations.

    Give those words a crude context-free spaCy classification so they
    still have a chance to enter a POS wordlist.

    Conversation-observed POS tags are NOT replaced by this.
    """

    unseen = [
        word
        for word in vocabulary
        if word not in observed_pos
    ]

    print(f"Classifying {len(unseen):,} vocabulary-only words...")

    # Each word gets its own tiny document.
    #
    # This is intentionally crude. The conversation corpus is the better
    # source whenever we have actual contextual observations.
    for doc in nlp.pipe(unseen, batch_size=128):
        if not doc:
            continue

        token = doc[0]
        word = normalize_word(token.text)
        pos = token.pos_

        if pos in LEXICAL_POS:
            observed_pos[word].add(pos)


# ============================================================
# BUILD WORDLISTS
# ============================================================

def build_wordlists(observed_pos):
    wordlists = defaultdict(set)

    for word, pos_set in observed_pos.items():
        for pos in pos_set:
            wordlists[pos].add(word)

    # Stable ordering makes output diffs less obnoxious.
    return {
        pos: sorted(words)
        for pos, words in sorted(wordlists.items())
    }


# ============================================================
# SAVE
# ============================================================

def save_outputs(vocabulary, wordlists, grammar_pool):
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)

    # --------------------------------------------------------
    # Complete vocabulary
    # --------------------------------------------------------

    vocabulary_path = OUTPUT_DIR / "vocabulary.txt"

    with vocabulary_path.open("w", encoding="utf-8") as f:
        for word in sorted(vocabulary):
            f.write(word + "\n")

    # --------------------------------------------------------
    # POS -> words
    # --------------------------------------------------------

    wordlists_path = OUTPUT_DIR / "wordlists.json"

    with wordlists_path.open("w", encoding="utf-8") as f:
        json.dump(
            wordlists,
            f,
            ensure_ascii=False,
            indent=2,
        )

    # --------------------------------------------------------
    # Grammar pool
    #
    # Deliberately retains duplicates.
    #
    # If:
    #   ["PRON", "VERB", "NOUN", "."]
    # occurs 300 times, it exists 300 times in this file.
    #
    # random.choice(grammar_pool) therefore gives us the
    # observed grammar distribution for free.
    # --------------------------------------------------------

    grammars_path = OUTPUT_DIR / "grammars.json"

    with grammars_path.open("w", encoding="utf-8") as f:
        json.dump(
            grammar_pool,
            f,
            ensure_ascii=False,
        )

    print()
    print("Saved:")
    print(f"  {vocabulary_path}")
    print(f"  {wordlists_path}")
    print(f"  {grammars_path}")


# ============================================================
# OPTIONAL: STUPID GENERATOR
# ============================================================

def generate_sentence(wordlists, grammar_pool):
    grammar = random.choice(grammar_pool)

    pieces = []

    for item in grammar:
        if item in wordlists:
            if not wordlists[item]:
                continue

            pieces.append(random.choice(wordlists[item]))

        else:
            # Anything that isn't a POS tag is punctuation.
            pieces.append(item)

    return format_sentence(pieces)


def format_sentence(pieces):
    """
    Bare-minimum punctuation spacing.

    This is cosmetic, not linguistic.
    """

    text = ""

    no_space_before = {
        ".", ",", "!", "?", ";", ":",
        ")", "]", "}",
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

    if text:
        text = text[0].upper() + text[1:]

    return text


# ============================================================
# MAIN
# ============================================================

def main():
    print("Loading spaCy...")
    nlp = spacy.load(SPACY_MODEL)

    print("Loading base vocabulary...")
    vocabulary = load_base_vocabulary(WORDLIST_PATH)
    print(f"Base vocabulary: {len(vocabulary):,} words")

    observed_pos, grammar_pool = process_conversations(
        nlp,
        CONVERSATION_ZIP_PATH,
        vocabulary,
    )

    print()
    print(f"Combined vocabulary: {len(vocabulary):,} words")
    print(f"Observed grammar instances: {len(grammar_pool):,}")

    classify_unseen_words(
        nlp,
        vocabulary,
        observed_pos,
    )

    wordlists = build_wordlists(observed_pos)

    print()
    print("POS wordlists:")

    for pos, words in wordlists.items():
        print(f"  {pos:6} {len(words):,}")

    save_outputs(
        vocabulary,
        wordlists,
        grammar_pool,
    )

    # --------------------------------------------------------
    # Print some nonsense immediately, because obviously.
    # --------------------------------------------------------

    print()
    print("=== NONSENSE ===")

    for _ in range(20):
        print(generate_sentence(wordlists, grammar_pool))


if __name__ == "__main__":
    main()