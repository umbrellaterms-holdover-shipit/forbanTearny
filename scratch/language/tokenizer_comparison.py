"""Compare what different tokenization policies retain; no paid calls."""
from forbantearny.language import search_tokens, index_tokens, corpus_tokens, analyze

TEXT = "The Floorkna isn't dog-like. Rie, 3.14, and queair!"
SPACY_MODEL = 'blank:en'  # explicit tokenizer-only mode; no model download


def main():
    print('Original:', TEXT)
    print('Search:', search_tokens(TEXT))
    print('Index:', index_tokens(TEXT))
    print('Corpus (literal, is_word, normalized):', corpus_tokens(TEXT))
    try:
        doc = analyze(TEXT, model=SPACY_MODEL)
    except (ImportError, OSError) as exc:
        print('Optional spaCy unavailable:', exc)
    else:
        print('spaCy:', [t.text for t in doc])
        if doc.has_annotation('POS'):
            print('Parts of speech:', [(t.text, t.pos_) for t in doc])


if __name__ == '__main__':
    main()
