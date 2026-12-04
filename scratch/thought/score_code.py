import re
from pathlib import Path


# ============================================================
# CONFIG
# ============================================================

BLOCK_PATH = Path("dumbmachinetextblock.txt")

MINED_SENTENCE = "Whatever. Swear at socialism."


# ============================================================
# LEVENSHTEIN DISTANCE
# ============================================================

def edit_distance(a, b):
    """
    Character-level Levenshtein distance.

    insertion = 1
    deletion = 1
    substitution = 1
    """

    if len(a) < len(b):
        a, b = b, a

    previous_row = list(range(len(b) + 1))

    for i, char_a in enumerate(a, start=1):
        current_row = [i]

        for j, char_b in enumerate(b, start=1):
            insertion = current_row[j - 1] + 1
            deletion = previous_row[j] + 1
            substitution = previous_row[j - 1] + (char_a != char_b)

            current_row.append(
                min(insertion, deletion, substitution)
            )

        previous_row = current_row

    return previous_row[-1]


# ============================================================
# SENTENCE-ISH SPLITTING
# ============================================================

def split_into_chunks(block):
    """
    Split on sentence-ending punctuation and blank lines.

    This is deliberately loose because dumb-machine output
    isn't guaranteed to have valid English punctuation.
    """

    chunks = re.split(
        r'(?<=[.!?])\s+|\n+',
        block
    )

    return [
        chunk.strip()
        for chunk in chunks
        if chunk.strip()
    ]


# ============================================================
# FIND BEST SOURCE SENTENCE
# ============================================================

def find_best_match(block, edited_sentence):
    chunks = split_into_chunks(block)

    best_chunk = None
    best_distance = None

    target_length = len(edited_sentence)

    for chunk in chunks:
        # Cheap filter:
        # If lengths are wildly different, don't bother
        # calculating full edit distance.
        length_difference = abs(len(chunk) - target_length)

        if best_distance is not None and length_difference > best_distance:
            continue

        distance = edit_distance(
            chunk.lower(),
            edited_sentence.lower(),
        )

        if best_distance is None or distance < best_distance:
            best_distance = distance
            best_chunk = chunk

    return best_chunk, best_distance


# ============================================================
# SCORING
# ============================================================

def score_sentence(sentence, distance, bonus_threshold=15):
    words = re.findall(r"\b[\w'-]+\b", sentence)

    word_count = len(words)

    score = 10
    score += word_count

    bonus = distance < bonus_threshold

    if bonus:
        score += 5

    return {
        "score": score,
        "word_count": word_count,
        "edit_distance": distance,
        "bonus": bonus,
    }


# ============================================================
# MAIN
# ============================================================

def main():
    block = BLOCK_PATH.read_text(
        encoding="utf-8"
    )

    original, distance = find_best_match(
        block,
        MINED_SENTENCE,
    )

    result = score_sentence(
        MINED_SENTENCE,
        distance,
    )

    print("ORIGINAL:")
    print(original)

    print()
    print("MINED:")
    print(MINED_SENTENCE)

    print()
    print(f"Edit distance: {result['edit_distance']}")
    print(f"Words:         {result['word_count']}")
    print(f"Bonus:         {'YES' if result['bonus'] else 'NO'}")
    print(f"Score:         {result['score']}")


if __name__ == "__main__":
    main()