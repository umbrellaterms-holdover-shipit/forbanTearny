"""Run 10 control and 10 FCCES counterfield trials.

Control:
- generator sees only TASK
- candidate is judged against a frozen snapshot of basins.txt
- control results do NOT modify basins.txt

Treatment:
- current basins.txt is converted into opposite-vector perturbation material
- generator sees TASK + perturbation, but NOT the basin text itself
- candidate is judged against the current basins
- NOVEL candidates are immediately appended to basins.txt
- the next treatment trial therefore builds its counterfield from the enlarged basin set

No command-line arguments. Edit values under ``if __name__ == "__main__":``.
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
    """Return strong vocabulary antipodes for one basin term."""
    lexeme = nlp.vocab[term]
    if not lexeme.has_vector or lexeme.vector_norm == 0:
        return []

    target = lexeme.vector.astype("float32", copy=True)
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
    matrix: np.ndarray,
    words: list[str],
    *,
    max_tokens: int | None,
    shuffle: bool,
    seed: int | None,
    repeats: int,
    pool_size: int,
) -> str:
    terms = basin_terms(nlp, basins_text)

    pools = {}
    for term in terms:
        pool = opposite_words(nlp, term, matrix, words, pool_size=pool_size)
        if pool:
            pools[term] = pool

    # random.Random(None) seeds from system entropy, so repeated runs are not
    # reproducible unless RANDOM_SEED is explicitly changed to an integer.
    rng = random.Random(seed)
    payload = []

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


def generate_control(model: str, task: str) -> str:
    """Control sees only the task. No basins and no perturbation."""
    return call_openrouter(
        model,
        [{"role": "user", "content": task.strip()}],
    ).strip()


def generate_treatment(model: str, task: str, counterfield: str) -> str:
    """Treatment sees the task plus counterfield, but never the basin text."""
    prompt = f"""{task.strip()}

RANDOM NOISE (Do not discard):
{counterfield}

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
    write_workspace(BASINS_PATH, mode, payload, root=DATA_DIR)


if __name__ == "__main__":
    GENERATOR_MODEL = "google/gemma-3-27b-it"
    JUDGE_MODEL = "deepseek/deepseek-v3.2"
    SPACY_MODEL = "en_core_web_lg"

    TASK = "Generate a novel mechanism for a fictional premise."
    TRIALS = 3

    MAX_COUNTERFIELD_TOKENS = None
    COUNTERFIELD_REPEATS = 1
    OPPOSITE_POOL_SIZE = 100
    SHUFFLE_COUNTERFIELD = True

    # None intentionally means fresh nondeterministic sampling every run.
    RANDOM_SEED = None

    nlp = spacy.load(SPACY_MODEL)
    matrix, words = vector_vocabulary(nlp)

    # Freeze the starting basin for all control judgments. Controls do not
    # mutate state and do not affect one another.
    control_basins = load_basins_text()

    print("=" * 80)
    print(f"CONTROL: {TRIALS} TRIALS")
    print("=" * 80)

    control_novel = 0
    for trial in range(1, TRIALS + 1):
        candidate = generate_control(GENERATOR_MODEL, TASK)
        judgment = judge_candidate(JUDGE_MODEL, candidate, control_basins)
        control_novel += judgment == "NOVEL"

        print(f"\n--- CONTROL {trial}/{TRIALS}: {judgment} ---")
        print(candidate)
        if judgment == "NOVEL":
            append_basin(candidate)
            print("APPENDED TO BASINS")

    print("\n" + "=" * 80)
    print(f"TREATMENT: {TRIALS} TRIALS")
    print("=" * 80)

    treatment_novel = 0
    for trial in range(1, TRIALS + 1):
        # Reload every trial because previous NOVEL treatment candidates expand
        # the basin immediately.
        basins_text = load_basins_text()

        counterfield = build_counterfield(
            nlp,
            basins_text,
            matrix,
            words,
            max_tokens=MAX_COUNTERFIELD_TOKENS,
            shuffle=SHUFFLE_COUNTERFIELD,
            seed=RANDOM_SEED,
            repeats=COUNTERFIELD_REPEATS,
            pool_size=OPPOSITE_POOL_SIZE,
        )
        save_counterfield(counterfield)

        candidate = generate_treatment(
            GENERATOR_MODEL,
            TASK,
            counterfield,
        )
        judgment = judge_candidate(JUDGE_MODEL, candidate, basins_text)
        treatment_novel += judgment == "NOVEL"

        print(f"\n--- TREATMENT {trial}/{TRIALS}: {judgment} ---")
        print(f"COUNTERFIELD TOKENS: {len(counterfield.split())}")
        print(candidate)

        if judgment == "NOVEL":
            append_basin(candidate)
            print("APPENDED TO BASINS")

    print("\n" + "=" * 80)
    print("RESULTS")
    print("=" * 80)
    print(f"CONTROL:   {control_novel}/{TRIALS} NOVEL")
    print(f"TREATMENT: {treatment_novel}/{TRIALS} NOVEL")
