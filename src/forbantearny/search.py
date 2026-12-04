from __future__ import annotations
from dataclasses import dataclass, field
from collections import Counter, defaultdict
import math
from typing import Callable, Iterable
from .language import search_tokens


@dataclass(slots=True)
class SearchDocument:
    id: str
    text: str
    metadata: dict


@dataclass
class SearchIndex:
    documents: dict[str, SearchDocument] = field(default_factory=dict)
    term_freqs: dict[str, Counter[str]] = field(default_factory=dict)
    doc_freqs: Counter[str] = field(default_factory=Counter)
    doc_lengths: dict[str, int] = field(default_factory=dict)
    avg_len: float = 0.0
    tokenizer: Callable[[str], list[str]] = field(default=search_tokens, kw_only=True)
    postings: dict[str, dict[str, None]] = field(default_factory=dict, init=False)

    def __post_init__(self) -> None:
        for doc_id, freqs in self.term_freqs.items():
            for term in freqs:
                self.postings.setdefault(term, {})[doc_id] = None

    def add(self, doc: SearchDocument) -> None:
        if doc.id in self.documents:
            self.remove(doc.id)
        terms = self.tokenizer(doc.text)
        freqs = Counter(terms)
        self.documents[doc.id] = doc
        self.term_freqs[doc.id] = freqs
        self.doc_lengths[doc.id] = len(terms)
        for term in freqs:
            self.doc_freqs[term] += 1
            self.postings.setdefault(term, {})[doc.id] = None
        self._refresh_avg_len()

    def remove(self, doc_id: str) -> None:
        freqs = self.term_freqs.pop(doc_id, Counter())
        for term in freqs:
            del self.postings[term][doc_id]
            self.doc_freqs[term] -= 1
            if self.doc_freqs[term] <= 0:
                del self.doc_freqs[term]
                del self.postings[term]
        self.documents.pop(doc_id, None)
        self.doc_lengths.pop(doc_id, None)
        self._refresh_avg_len()

    def _refresh_avg_len(self) -> None:
        self.avg_len = sum(self.doc_lengths.values()) / max(1, len(self.doc_lengths))

    def search(self, query: str, limit: int = 10) -> list[tuple[SearchDocument, float]]:
        qterms = self.tokenizer(query)
        if not qterms:
            return []
        scores: dict[str, float] = defaultdict(float)
        n_docs = max(1, len(self.documents))
        k1 = 1.5
        b = 0.75
        for term in qterms:
            df = self.doc_freqs.get(term, 0)
            if df == 0:
                continue
            idf = math.log(1 + (n_docs - df + 0.5) / (df + 0.5))
            for doc_id in self.postings.get(term, {}):
                tf = self.term_freqs[doc_id][term]
                length = self.doc_lengths.get(doc_id, 0)
                denom = tf + k1 * (1 - b + b * length / max(1e-9, self.avg_len))
                scores[doc_id] += idf * (tf * (k1 + 1)) / denom
        ranked = sorted(scores.items(), key=lambda kv: kv[1], reverse=True)[:limit]
        return [(self.documents[doc_id], score) for doc_id, score in ranked]

    def match(self, query: str, mode: str = "and") -> list[SearchDocument]:
        """AND/OR matching, ranked by raw query-term frequency (not BM25)."""
        if mode not in {"and", "or"}:
            raise ValueError("mode must be 'and' or 'or'")
        terms = self.tokenizer(query)
        if not terms:
            return []
        sets = [set(self.postings.get(term, {})) for term in terms]
        ids = set.intersection(*sets) if mode == "and" else set.union(*sets)
        ranked = sorted(ids, key=lambda mid: (
            -sum(self.term_freqs[mid][term] for term in terms), mid))
        return [self.documents[mid] for mid in ranked]

    def to_dict(self) -> dict:
        return {
            "documents": {k: {"text": v.text, "metadata": v.metadata} for k, v in self.documents.items()},
            "doc_freqs": dict(self.doc_freqs),
            "doc_lengths": self.doc_lengths,
            "avg_len": self.avg_len,
        }


def build_search_index(docs: Iterable[SearchDocument], *,
                       tokenizer: Callable[[str], list[str]] = search_tokens) -> SearchIndex:
    idx = SearchIndex(tokenizer=tokenizer)
    for doc in docs:
        idx.add(doc)
    return idx


@dataclass(slots=True)
class ParsedQuery:
    terms: list[str]
    phrases: list[str]
    required: list[str]
    excluded: list[str]


def parse_query(query: str) -> ParsedQuery:
    import shlex
    parts = shlex.split(query)
    terms, phrases, required, excluded = [], [], [], []
    for part in parts:
        target = terms
        raw = part
        if part.startswith("+"):
            target = required
            raw = part[1:]
        elif part.startswith("-"):
            target = excluded
            raw = part[1:]
        if " " in raw:
            phrases.append(raw)
        else:
            target.append(raw)
    return ParsedQuery(terms, phrases, required, excluded)
