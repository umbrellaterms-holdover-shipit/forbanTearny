"""Small character-transition experiment; no models or network required."""
from collections import Counter, defaultdict
import random
import re

from .corpus import corpus_tokens


def seed_words(text):
    """Extract lowercase ASCII alphabetic words, retaining corpus frequency."""
    return [normal for _, lexical, normal in corpus_tokens(text)
            if lexical and re.fullmatch(r'[a-z]+', normal)]


def _transitions(word, order):
    padded = '^' * order + word + '$'
    for i in range(order, len(padded)):
        yield padded[i-order:i], padded[i]


def word_model(seeds, feedback=(), *, order=2, boost=4):
    """Train character transitions with positive and negative spelling feedback.

    Feedback is an iterable of (word, accepted_bool) pairs. Rejections reduce
    weights of existing transitions; accepted words add and reinforce them.
    This is an orthographic heuristic, not an acoustic model.
    """
    if not isinstance(order, int) or not 1 <= order <= 5:
        raise ValueError('order must be an integer from 1 to 5')
    if not isinstance(boost, int) or boost < 1:
        raise ValueError('boost must be a positive integer')
    positive = defaultdict(Counter)
    negative = defaultdict(Counter)
    for word in seeds:
        if not re.fullmatch(r'[a-z]+', word):
            raise ValueError('seeds must be lowercase ASCII words')
        for context, char in _transitions(word, order):
            positive[context][char] += 1
    for word, accepted in feedback:
        if not re.fullmatch(r'[a-z]+', word) or type(accepted) is not bool:
            raise ValueError('feedback must contain lowercase ASCII words and booleans')
        target = positive if accepted else negative
        for context, char in _transitions(word, order):
            target[context][char] += boost if accepted else 1
    if not positive:
        raise ValueError('at least one seed or accepted word is required')
    return {context: {char: count / (1 + negative[context][char])
                      for char, count in counts.items()}
            for context, counts in positive.items()}


def propose_word(model, *, rng=None, min_length=4, max_length=12,
                 exclude=(), attempts=300):
    """Return an unseen candidate or None after bounded attempts.

    The caller owns the random generator and exclusion history. A model is a
    plain dictionary produced by word_model, with no external state.
    """
    if not 1 <= min_length <= max_length or attempts < 1:
        raise ValueError('invalid length range or attempts')
    if not model:
        raise ValueError('empty model')
    order = len(next(iter(model)))
    rng = random.Random() if rng is None else rng
    excluded = set(exclude)
    for _ in range(attempts):
        context = '^' * order
        word = ''
        for _ in range(max_length + 1):
            choices = model.get(context)
            if not choices:
                break
            chars = sorted(choices)
            char = rng.choices(chars, weights=[choices[c] for c in chars])[0]
            if char == '$':
                if min_length <= len(word) <= max_length and word not in excluded:
                    return word
                break
            if len(word) == max_length:
                break
            word += char
            context = (context + char)[-order:]
    return None
