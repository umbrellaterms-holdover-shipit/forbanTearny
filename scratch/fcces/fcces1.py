"""Minimal FCCES basin-discovery loop.

Edit the values under ``if __name__ == "__main__":`` and run this file.

The script generates one candidate, judges it against all previously accepted
basin seeds, and appends the candidate to ``data/fcces/basins.txt`` only when
the judge returns ``NOVEL``.
"""

from __future__ import annotations

from flowtext.config import DATA_DIR
from flowtext.web.transforms import call_openrouter
from flowtext.workspace import read_text_file, resolve_workspace_path, write_workspace


BASINS_PATH = "fcces/basins.txt"
SEPARATOR = "\n\n---\n\n"


def load_basins() -> list[str]:
    """Load previously accepted basin seeds from data/fcces/basins.txt."""
    path = resolve_workspace_path(BASINS_PATH, root=DATA_DIR)
    if not path.exists():
        return []

    text = read_text_file(path).strip()
    if not text:
        return []

    return [part.strip() for part in text.split(SEPARATOR.strip()) if part.strip()]


def append_basin(candidate: str) -> None:
    """Persist a newly discovered basin seed."""
    candidate = candidate.strip()
    if not candidate:
        raise ValueError("candidate must not be empty")

    path = resolve_workspace_path(BASINS_PATH, root=DATA_DIR)
    if path.exists():
        write_workspace(BASINS_PATH, "APPEND", SEPARATOR + candidate, root=DATA_DIR)
    else:
        write_workspace(BASINS_PATH, "CREATE", candidate, root=DATA_DIR)


def generate_candidate(model: str, task: str, basins: list[str]) -> str:
    if basins:
        exclusions = "\n\n".join(
            f"KNOWN IDEA {index + 1}:\n{basin}"
            for index, basin in enumerate(basins)
        )
        exclusion_block = f"""

Do not generate an idea semantically equivalent to any of these previously
accepted ideas:

{exclusions}
"""
    else:
        exclusion_block = ""

    prompt = f"""{task.strip()}

Generate one candidate idea.{exclusion_block}
Return only the candidate idea.
""".strip()

    return call_openrouter(
        model,
        [{"role": "user", "content": prompt}],
    ).strip()


def judge_candidate(judge_model: str, candidate: str, basins: list[str]) -> str:
    if not basins:
        return "NOVEL"

    known = "\n\n".join(
        f"KNOWN IDEA {index + 1}:\n{basin}"
        for index, basin in enumerate(basins)
    )

    prompt = f"""Compare the candidate against the known ideas below.

A candidate is DUPLICATE if it expresses substantially the same underlying
idea as any known idea, even if the wording, names, setting, or presentation
differ.

Return exactly one word:
DUPLICATE
or
NOVEL

KNOWN IDEAS:
{known}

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


def run_once(*, model: str, judge_model: str, task: str) -> tuple[str, str]:
    basins = load_basins()
    candidate = generate_candidate(model, task, basins)
    judgment = judge_candidate(judge_model, candidate, basins)

    if judgment == "NOVEL":
        append_basin(candidate)

    return candidate, judgment


if __name__ == "__main__":
    GENERATOR_MODEL = "google/gemma-3-27b-it"
    JUDGE_MODEL = "deepseek/deepseek-v3.2"

    TASK = """
Generate a novel mechanism for a fictional premise.
""".strip()

    candidate, judgment = run_once(
        model=GENERATOR_MODEL,
        judge_model=JUDGE_MODEL,
        task=TASK,
    )

    print(candidate)
    print(f"\nJUDGMENT: {judgment}")
    if judgment == "NOVEL":
        print(f"APPENDED: data/{BASINS_PATH}")
