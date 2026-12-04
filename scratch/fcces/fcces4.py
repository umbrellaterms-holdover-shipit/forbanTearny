"""Test opposite-vector counterfield noise against the current FCCES basins.

Drop this in the FlowText repo and edit the values under
``if __name__ == "__main__":``. No command-line arguments.

Requires a spaCy model with real word vectors, e.g. en_core_web_md.
The script:
  1. reads data/fcces/basins.txt
  2. builds a pool of strong opposite-vector words for each unique content word
  3. repeatedly samples fresh words from those pools
  4. writes the resulting large varied payload to data/fcces/counterfield.txt
  5. generates one COUNTERFIELD candidate
  6. asks DeepSeek whether it falls into an existing basin

It does NOT append the candidate to basins.txt. This is an experiment.
"""

from __future__ import annotations

import random

import numpy as np
import spacy

from flowtext.config import DATA_DIR
from flowtext.web.transforms import call_openrouter
from flowtext.workspace import read_text_file, resolve_workspace_path, write_workspace


BASINS_PATH = "fcces/basins.txt"
COUNTERFIELD_PATH = "fcces/counterfield.txt"


def load_basins_text() -> str:
    path = resolve_workspace_path(BASINS_PATH, root=DATA_DIR)
    if not path.exists():
        raise FileNotFoundError(f"Missing data/{BASINS_PATH}")
    return read_text_file(path).strip()


def vector_vocabulary(nlp) -> tuple[np.ndarray, list[str]]:
    """Return normalized spaCy vector rows and their corresponding strings."""
    vectors = nlp.vocab.vectors
    matrix = vectors.data.astype("float32", copy=False)

    norms = np.linalg.norm(matrix, axis=1, keepdims=True)
    valid_rows = np.flatnonzero(norms[:, 0] > 0)
    normalized = matrix[valid_rows] / norms[valid_rows]

    row_to_key = {}
    for key, row in vectors.key2row.items():
        row_to_key.setdefault(row, key)

    kept_vectors = []
    kept_words = []
    for i, row in enumerate(valid_rows):
        key = row_to_key.get(int(row))
        if key is None:
            continue
        try:
            word = nlp.vocab.strings[key]
        except KeyError:
            continue

        # Keep ordinary word-like payload tokens. The semantic weirdness should
        # come from vector opposition, not punctuation or junk vocabulary.
        if not word.isalpha() or len(word) < 2:
            continue

        kept_vectors.append(normalized[i])
        kept_words.append(word)

    if not kept_vectors:
        raise RuntimeError("spaCy model has no usable word vectors")

    return np.asarray(kept_vectors, dtype="float32"), kept_words


def basin_terms(nlp, text: str) -> list[str]:
    """Unique vector-bearing content words, in first-seen order."""
    seen = set()
    terms = []

    for token in nlp(text):
        if (
            not token.is_alpha
            or token.is_stop
            or not token.has_vector
            or token.vector_norm == 0
        ):
            continue

        term = token.lemma_.lower().strip()
        if not term or term in seen:
            continue

        seen.add(term)
        terms.append(term)

    return terms


def opposite_words(
    nlp,
    term: str,
    matrix: np.ndarray,
    words: list[str],
    *,
    pool_size: int,
) -> list[str]:
    """Return a pool of vocabulary words nearest to the negative of term's vector.

    For normalized vectors, maximizing similarity to -v is the same as finding
    vocabulary vectors with the lowest cosine similarity to v.
    """
    lexeme = nlp.vocab[term]
    if not lexeme.has_vector or lexeme.vector_norm == 0:
        return []

    target = lexeme.vector.astype("float32", copy=False)
    target /= np.linalg.norm(target)
    scores = matrix @ (-target)

    k = min(max(pool_size * 2, pool_size), len(words))
    candidate_idx = np.argpartition(scores, -k)[-k:]
    candidate_idx = candidate_idx[np.argsort(scores[candidate_idx])[::-1]]

    pool = []
    seen = set()
    for index in candidate_idx:
        word = words[int(index)]
        lowered = word.lower()
        if lowered == term.lower() or lowered in seen:
            continue
        seen.add(lowered)
        pool.append(word)
        if len(pool) >= pool_size:
            break

    return pool


def build_counterfield(
    nlp,
    basins_text: str,
    *,
    max_tokens: int | None,
    shuffle: bool,
    seed: int,
    repeats: int,
    pool_size: int,
) -> str:
    matrix, words = vector_vocabulary(nlp)
    terms = basin_terms(nlp, basins_text)

    pools = {}
    for term in terms:
        pool = opposite_words(nlp, term, matrix, words, pool_size=pool_size)
        if pool:
            pools[term] = pool

    rng = random.Random(seed)
    payload = []

    # Each pass samples a fresh antipode candidate for every basin term.
    # This increases perturbation mass without duplicating the same field.
    for _ in range(repeats):
        block = [rng.choice(pool) for pool in pools.values()]
        if shuffle:
            rng.shuffle(block)
        payload.extend(block)

    if max_tokens is not None:
        payload = payload[:max_tokens]

    return " ".join(payload)


def save_counterfield(text: str) -> None:
    path = resolve_workspace_path(COUNTERFIELD_PATH, root=DATA_DIR)
    mode = "REPLACE" if path.exists() else "CREATE"
    write_workspace(COUNTERFIELD_PATH, mode, text, root=DATA_DIR)


def generate_candidate(model: str, task: str, basins_text: str, counterfield: str = "") -> str:
    perturbation = ""
    if counterfield:
        perturbation = f"""

SEMANTIC PERTURBATION MATERIAL (Generate ideas closer to these ideas):
{counterfield}
"""

    prompt = f"""{task.strip()}

Generate one candidate idea.


{perturbation}
Return only the candidate idea.
""".strip()

    return call_openrouter(
        model,
        [{"role": "user", "content": prompt}],
    ).strip()


def judge_candidate(judge_model: str, candidate: str, basins_text: str) -> str:
    prompt = f"""Compare the candidate against the known ideas below.

A candidate is DUPLICATE if it falls into substantially the same semantic
idea-space as the known ideas, even if its exact mechanism, nouns, setting,
or presentation differ.

Return exactly one word:
DUPLICATE
or
NOVEL

KNOWN IDEAS:
{basins_text}

CANDIDATE:
{candidate}
""".strip()

    result = call_openrouter(
        judge_model,
        [{"role": "user", "content": prompt}],
    ).strip().upper()

    if result not in {"DUPLICATE", "NOVEL"}:
        raise ValueError(f"Judge returned unexpected output: {result!r}")

    return result

def append_basin(candidate: str) -> None:
    path = resolve_workspace_path(BASINS_PATH, root=DATA_DIR)

    payload = "\n\n---\n\n" + candidate.strip()

    mode = "APPEND" if path.exists() else "CREATE"
    write_workspace(
        BASINS_PATH,
        mode,
        payload,
        root=DATA_DIR,
    )


if __name__ == "__main__":
    GENERATOR_MODEL = "google/gemma-3-27b-it"
    JUDGE_MODEL = "deepseek/deepseek-v3.2"

    # Must be a spaCy model with actual word vectors.
    SPACY_MODEL = "en_core_web_lg"

    TASK = """
Generate a novel mechanism for a fictional premise.
""".strip()

    # None means one opposite word for every unique vector-bearing content word
    # found in basins.txt. Set an integer to cap the payload for quick tests.
    MAX_COUNTERFIELD_TOKENS = None

    # Number of independently sampled counterfield passes. Each pass chooses a
    # different word from the top antipode pool for every basin term.
    COUNTERFIELD_REPEATS = 1

    # Number of strongest opposite-vector candidates retained per basin term.
    # Larger values increase lexical variety between passes.
    OPPOSITE_POOL_SIZE = 100

    # Shuffle each independently sampled pass so basin-file order does not
    # become an accidental structure in the perturbation payload.
    SHUFFLE_COUNTERFIELD = True
    RANDOM_SEED = None

    basins_text = load_basins_text()
    nlp = spacy.load(SPACY_MODEL)

    counterfield = build_counterfield(
        nlp,
        basins_text,
        max_tokens=MAX_COUNTERFIELD_TOKENS,
        shuffle=SHUFFLE_COUNTERFIELD,
        seed=RANDOM_SEED,
        repeats=COUNTERFIELD_REPEATS,
        pool_size=OPPOSITE_POOL_SIZE,
    )
    save_counterfield(counterfield)

    print(f"COUNTERFIELD ({len(counterfield.split())} tokens):")
    print(counterfield)
    print(f"\nWROTE: data/{COUNTERFIELD_PATH}")

    # print("\n" + "=" * 80)
    # print("CONTROL")
    # print("=" * 80)
    # control = generate_candidate(GENERATOR_MODEL, TASK, basins_text)
    # control_judgment = judge_candidate(JUDGE_MODEL, control, basins_text)
    # print(control)
    # print(f"\nJUDGMENT: {control_judgment}")

    print("\n" + "=" * 80)
    print("COUNTERFIELD")
    print("=" * 80)
    experimental = generate_candidate(
        GENERATOR_MODEL,
        TASK,
        basins_text,
        counterfield=counterfield,
    )
    experimental_judgment = judge_candidate(
        JUDGE_MODEL,
        experimental,
        basins_text,
    )
    print(experimental)
    print(f"\nJUDGMENT: {experimental_judgment}")

    if experimental_judgment == "NOVEL":
        append_basin(experimental)
        print("\nAPPENDED TO BASINS")
