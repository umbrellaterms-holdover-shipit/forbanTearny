# Language operations (Build 0006)

These are intentionally different tokenization policies, extracted from the existing ApexDev and Dumb Machine code. Importing them does not load spaCy, read a model, or contact a network.

```python
from forbantearny.language import search_tokens, index_tokens, corpus_tokens, analyze
text = "The Floorkna isn't dog-like."
print(search_tokens(text))
print(index_tokens(text))
print(corpus_tokens(text))
print([token.text for token in analyze(text, model='blank:en')])
```

- `search_tokens(text, stopwords=None)` lowercases ASCII search tokens, discards punctuation except apostrophes and underscores, and removes the legacy default stopwords. Supply an empty set to keep all terms.
- `index_tokens(text)` uses the same regex without removing stopwords. `shingles(tokens, n=3)` returns distinct adjacent n-grams as a set of tuples.
- `corpus_tokens(text)` returns `(literal, is_word, normalized)` tuples, preserving case, apostrophes, hyphenated words, numeric tokens, and punctuation under the original regex policy. Normalization lowercases lexical tokens and replaces curly apostrophes. This is not lossless Unicode tokenization; e.g. non-ASCII letters and underscores can be omitted under the existing policy. `split_sentences` is heuristic; `render_tokens` reconstructs approximate spacing, not the original text.
- `analyze(text, model=None, root=None)` returns a spaCy Doc. `model` overrides `[nlp].model` in config.toml; default `en_core_web_sm`. Supported installed English packages: `en_core_web_sm`, `en_core_web_md`, `en_core_web_lg`, `en_core_web_trf`. `blank:en` is an explicit tokenizer-only alternative; it does not infer POS, entities, dependencies or lemmas. Requires spaCy (already in the `ml` extra). Missing packages/models raise an exception; nothing is downloaded. Pipelines are lazily cached per process (up to two); `clear_nlp_cache()` drops cached references.

ApexDev's `search.tokenizer` and `indexes.tokenizer` delegate to the shared regex implementation. Dumb Machine's `corpus.tokenizer` delegates to shared lexical functions and reconstructs its original `Token` dataclass, preserving its type identity and public constants.

## Try it

Run `python scratch/language/tokenizer_comparison.py` from project root after installing the package, or set `$env:PYTHONPATH = "src"` first. Change `TEXT` and `SPACY_MODEL` at the top. The default blank model needs spaCy installed but no trained weights. Compare what happens to invented words, punctuation, contractions, and decimal numbers under each policy. This does not judge pronounceability or grammatical validity.

## Validation limits

Real spaCy blank English tokenization ran on Linux. Trained spaCy models were absent; model loading and cache semantics were tested with mocks. Windows Python 3.12 and full legacy integration remain unverified. Legacy database/search tests are blocked by missing non-Python assets in the inherited archive (see BACKLOG.md).
