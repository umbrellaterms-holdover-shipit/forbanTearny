"""Independent search, corpus, and optional English NLP operations."""
from .search import search_tokens, index_tokens, shingles
from .corpus import corpus_tokens, normalize_word, split_sentences, render_tokens
from .nlp import analyze, clear_nlp_cache

__all__ = ['search_tokens', 'index_tokens', 'shingles', 'corpus_tokens',
           'normalize_word', 'split_sentences', 'render_tokens', 'analyze', 'clear_nlp_cache']

from .words import seed_words, word_model, propose_word
__all__ += ['seed_words', 'word_model', 'propose_word']
