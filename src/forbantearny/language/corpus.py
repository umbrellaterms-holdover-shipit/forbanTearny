from __future__ import annotations

import re


WORD_PATTERN = r"[A-Za-z]+(?:['’\-][A-Za-z]+)*"
TOKEN_RE = re.compile(rf"{WORD_PATTERN}|\d+(?:[.,]\d+)*|[^\w\s]", re.UNICODE)
WORD_RE = re.compile(rf"^{WORD_PATTERN}$")
SENTENCE_RE = re.compile(r"[^.!?\n]+(?:[.!?]+(?:[\"'’”)]*)|$)", re.MULTILINE)
NO_SPACE_BEFORE = frozenset(".,!?;:%)]}")
NO_SPACE_AFTER = frozenset("([{“")


def normalize_word(text: str) -> str:
    return text.lower().replace("’", "'")


def corpus_tokens(text: str) -> list[tuple[str, bool, str | None]]:
    result = []
    for match in TOKEN_RE.finditer(text):
        literal = match.group(0)
        lexical = bool(WORD_RE.fullmatch(literal))
        result.append((literal, lexical, normalize_word(literal) if lexical else None))
    return result


def split_sentences(text: str) -> list[str]:
    return [match.group(0).strip() for match in SENTENCE_RE.finditer(text) if match.group(0).strip()]


def render_tokens(tokens: list[str]) -> str:
    output = ""
    for token in tokens:
        if not output:
            output = token
        elif token[0] in NO_SPACE_BEFORE or output[-1] in NO_SPACE_AFTER:
            output += token
        else:
            output += " " + token
    return output

