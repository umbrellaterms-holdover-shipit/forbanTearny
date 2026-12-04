"""Lazy, offline spaCy access. No model downloads or implicit blank fallback."""
from functools import lru_cache
from ..config import load_config
from ..resources import SPACY_MODELS


@lru_cache(maxsize=2)
def _load(model):
    import spacy
    if model == 'blank:en':
        return spacy.blank('en')
    try:
        return spacy.load(model)
    except OSError as exc:
        raise OSError(f'Local spaCy model {model!r} could not be loaded. Install it in the active interpreter or explicitly select blank:en.') from exc


def analyze(text, *, model=None, root=None):
    """Return a spaCy Doc. Explicit blank:en provides tokenization only."""
    if model is None:
        model = load_config(root).get('nlp', {}).get('model', 'en_core_web_sm')
    if model not in (*SPACY_MODELS, 'blank:en'):
        raise ValueError(f'Unsupported local English spaCy model: {model!r}')
    return _load(model)(text)


def clear_nlp_cache():
    """Release cached pipeline references; subsequent calls reload the pipeline."""
    _load.cache_clear()
