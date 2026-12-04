"""Preserve Dumb Machine's Token identity while sharing lexical operations."""
from ..models import Token
from forbantearny.language.corpus import (WORD_PATTERN, TOKEN_RE, WORD_RE, SENTENCE_RE,
    NO_SPACE_BEFORE, NO_SPACE_AFTER, normalize_word, split_sentences, render_tokens, corpus_tokens)

def tokenize(text: str) -> list[Token]:
    return [Token(*row) for row in corpus_tokens(text)]
