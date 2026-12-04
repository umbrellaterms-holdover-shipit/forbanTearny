"""FCCES counterfield experiment, v2.

Single-path experiment. Edit the values under ``if __name__ == "__main__":``.
No command-line arguments.

What changed from v1:
- filters spaCy's vector vocabulary aggressively for ordinary-looking words
- uses lexical frequency rank when available to suppress vector-vocabulary junk
- finds strongly anti-correlated COMMON words for basin terms
- keeps only a small set of counterfield anchors
- repeats/samples those anchors into a larger payload so the perturbation has
  a stable semantic presence instead of becoming lexical confetti
- generates one candidate and asks DeepSeek whether it still falls into the
  existing basin

Requires a spaCy model with real word vectors, e.g. en_core_web_md.
"""

from __future__ import annotations

import random
import re
from pathlib import Path

import numpy as np
import spacy

from flowtext.config import DATA_DIR
from flowtext.web.transforms import call_openrouter
from flowtext.workspace import read_text_file, resolve_workspace_path, write_workspace


BASINS_PATH = "fcces/basins.txt"
COUNTERFIELD_PATH = "fcces/counterfield.txt"


# Reject the kinds of lexical debris that dominated the first experiment.
REPEATED_CHAR_RE = re.compile(r"(.)\1\1", re.IGNORECASE)


def load_basins_text() -> str:
    path = resolve_workspace_path(BASINS_PATH, root=DATA_DIR)
    if not path.exists():
        raise FileNotFoundError(f"Missing data/{BASINS_PATH}")
    return read_text_file(path).strip()


def ordinary_vector_vocabulary(
    nlp,
    *,
    max_rank: int = 50_000,
    min_length: int = 4,
    max_length: int = 14,
) -> tuple[np.ndarray, list[str], np.ndarray]:
    """Build a normalized matrix of ordinary-looking vector words.

    spaCy's raw vector table contains names, abbreviations, fragments,
    multilingual tokens, misspellings, and internet debris. ``Lexeme.rank`` is
    used as a rough frequency prior so the counterfield is made from words the
    language model can plausibly treat as semantic content.

    Returns:
        matrix: normalized vectors
        words: corresponding lowercase strings
        ranks: spaCy lexical ranks (lower is more common)
    """
    vectors = nlp.vocab.vectors
    matrix = vectors.data.astype("float32", copy=False)

    row_to_key: dict[int, int] = {}
    for key, row in vectors.key2row.items():
        row_to_key.setdefault(int(row), int(key))

    kept_vectors: list[np.ndarray] = []
    kept_words: list[str] = []
    kept_ranks: list[int] = []
    seen: set[str] = set()

    for row in range(matrix.shape[0]):
        key = row_to_key.get(row)
        if key is None:
            continue

        try:
            word = nlp.vocab.strings[key]
        except KeyError:
            continue

        lower = word.lower()
        lex = nlp.vocab[lower]

        if lower in seen:
            continue
        if word != lower:  # suppress proper names / acronym-ish variants
            continue
        if not lower.isascii() or not lower.isalpha():
            continue
        if not (min_length <= len(lower) <= max_length):
            continue
        if lex.is_stop:
            continue
        if REPEATED_CHAR_RE.search(lower):
            continue
        if not lex.has_vector or lex.vector_norm == 0:
            continue

        # spaCy uses a large sentinel for unknown/unranked words.
        rank = int(lex.rank)
        if rank <= 0 or rank > max_rank:
            continue

        vec = matrix[row]
        norm = float(np.linalg.norm(vec))
        if norm == 0:
            continue

        seen.add(lower)
        kept_vectors.append(vec / norm)
        kept_words.append(lower)
        kept_ranks.append(rank)

    if not kept_vectors:
        raise RuntimeError(
            "No usable common-word vectors survived filtering. "
            "Try increasing MAX_VOCAB_RANK."
        )

    return (
        np.asarray(kept_vectors, dtype="float32"),
        kept_words,
        np.asarray(kept_ranks, dtype="int32"),
    )


def basin_terms(nlp, text: str) -> list[str]:
    """Unique vector-bearing basin lemmas, preserving first-seen order."""
    seen: set[str] = set()
    terms: list[str] = []

    for token in nlp(text):
        if (
            not token.is_alpha
            or token.is_stop
            or not token.has_vector
            or token.vector_norm == 0
        ):
            continue

        term = token.lemma_.lower().strip()
        if (
            not term
            or not term.isascii()
            or len(term) < 4
            or term in seen
        ):
            continue

        seen.add(term)
        terms.append(term)

    return terms


def opposite_candidates_for_term(
    nlp,
    term: str,
    matrix: np.ndarray,
    words: list[str],
    ranks: np.ndarray,
    *,
    candidates_per_term: int,
    search_width: int,
) -> list[tuple[str, float, int]]:
    """Return ordinary words strongly anti-correlated with one basin term.

    We still honor the original experiment: every basin term contributes an
    opposite-direction search. The difference is that the search space is now
    restricted to ordinary vocabulary and frequency is used as a tie-breaker.
    """
    lex = nlp.vocab[term]
    if not lex.has_vector or lex.vector_norm == 0:
        return []

    target = lex.vector.astype("float32", copy=False)
    target = target / np.linalg.norm(target)

    # Lower cosine similarity means farther/opposite semantic direction.
    similarities = matrix @ target
    width = min(search_width, len(words))
    farthest = np.argpartition(similarities, width - 1)[:width]

    # Primarily prefer strong anti-correlation, secondarily prefer common words.
    ordered = sorted(
        farthest,
        key=lambda i: (float(similarities[i]), int(ranks[i])),
    )

    output: list[tuple[str, float, int]] = []
    for i in ordered:
        word = words[int(i)]
        if word == term:
            continue
        output.append((word, float(similarities[i]), int(ranks[i])))
        if len(output) >= candidates_per_term:
            break

    return output


def build_counterfield(
    nlp,
    basins_text: str,
    *,
    max_vocab_rank: int,
    candidates_per_term: int,
    search_width: int,
    anchor_count: int,
    payload_tokens: int,
    seed: int,
) -> tuple[str, list[str]]:
    matrix, words, ranks = ordinary_vector_vocabulary(
        nlp,
        max_rank=max_vocab_rank,
    )
    terms = basin_terms(nlp, basins_text)

    # Pool evidence from every basin term. If the same opposite word appears
    # for several terms, that is useful: it is a candidate stable direction.
    stats: dict[str, dict[str, float]] = {}

    for term in terms:
        for word, similarity, rank in opposite_candidates_for_term(
            nlp,
            term,
            matrix,
            words,
            ranks,
            candidates_per_term=candidates_per_term,
            search_width=search_width,
        ):
            record = stats.setdefault(
                word,
                {
                    "hits": 0.0,
                    "similarity_sum": 0.0,
                    "best_similarity": 1.0,
                    "rank": float(rank),
                },
            )
            record["hits"] += 1.0
            record["similarity_sum"] += similarity
            record["best_similarity"] = min(record["best_similarity"], similarity)
            record["rank"] = min(record["rank"], float(rank))

    if not stats:
        raise RuntimeError("Could not derive any counterfield candidates")

    # Favor words that recur as opposites to multiple basin terms. Then favor
    # stronger opposition and more common vocabulary. This intentionally seeks
    # a *stable counter-attractor*, not maximum lexical diversity.
    def anchor_score(item: tuple[str, dict[str, float]]) -> tuple[float, float, float]:
        _, s = item
        avg_similarity = s["similarity_sum"] / s["hits"]
        return (-s["hits"], avg_similarity, s["rank"])

    anchors = [
        word
        for word, _ in sorted(stats.items(), key=anchor_score)[:anchor_count]
    ]

    # Repetition is deliberate. The first version had hundreds of unrelated
    # singleton tokens; here we give a small counterfield enough token mass to
    # become a real contextual influence.
    rng = random.Random(seed)
    payload = [rng.choice(anchors) for _ in range(payload_tokens)]

    return " ".join(payload), anchors


def save_counterfield(text: str) -> None:
    path = resolve_workspace_path(COUNTERFIELD_PATH, root=DATA_DIR)
    mode = "REPLACE" if path.exists() else "CREATE"
    write_workspace(COUNTERFIELD_PATH, mode, text, root=DATA_DIR)


def generate_candidate(
    model: str,
    task: str,
    basins_text: str,
    counterfield: str,
) -> str:
    prompt = f"""{task.strip()}

Generate one candidate idea.

Do not generate an idea semantically equivalent to any of these previously
accepted ideas:

{basins_text}

SEMANTIC COUNTERFIELD:
The following words are intentional semantic perturbation material. Do not
explain or discuss them. Allow them to influence the direction of generation:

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


if __name__ == "__main__":
    GENERATOR_MODEL = "google/gemma-3-27b-it"
    JUDGE_MODEL = "deepseek/deepseek-v3.2"
    SPACY_MODEL = "en_core_web_lg"

    TASK = """
Generate a novel mechanism for a fictional premise.
""".strip()

    # Vocabulary filtering. Lower rank = more common according to spaCy.
    # If too few words survive on your installed model, raise this.
    MAX_VOCAB_RANK = 50_000

    # For each basin term, inspect this many far-away ordinary words and keep
    # the strongest few as evidence for possible counterfield anchors.
    SEARCH_WIDTH = 200
    CANDIDATES_PER_TERM = 8

    # Small stable vocabulary, large repeated payload.
    ANCHOR_COUNT = 40
    COUNTERFIELD_TOKENS = 400
    RANDOM_SEED = 1

    basins_text = load_basins_text()
    nlp = spacy.load(SPACY_MODEL)

    counterfield, anchors = build_counterfield(
        nlp,
        basins_text,
        max_vocab_rank=MAX_VOCAB_RANK,
        candidates_per_term=CANDIDATES_PER_TERM,
        search_width=SEARCH_WIDTH,
        anchor_count=ANCHOR_COUNT,
        payload_tokens=COUNTERFIELD_TOKENS,
        seed=RANDOM_SEED,
    )
    save_counterfield(counterfield)

    print("COUNTERFIELD ANCHORS:")
    print(" ".join(anchors))
    print(f"\nWROTE: data/{COUNTERFIELD_PATH}")

    print("\n" + "=" * 80)
    print("GENERATED CANDIDATE")
    print("=" * 80)

    candidate = generate_candidate(
        GENERATOR_MODEL,
        TASK,
        basins_text,
        counterfield,
    )
    print(candidate)

    judgment = judge_candidate(JUDGE_MODEL, candidate, basins_text)
    print(f"\nJUDGMENT: {judgment}")
