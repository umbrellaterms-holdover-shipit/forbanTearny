from __future__ import annotations

import json
import math
from dataclasses import dataclass
from typing import Sequence
from tqdm import tqdm

from .corpus.tokenizer import render_tokens
from .db.database import Database
from .representation.latent import LatentMembershipModel
from .query_learning import standard_probe_words


INDUCTION_VERSION = "supported-open-queries-v2"


@dataclass(frozen=True)
class GrammarMiningSummary:
    queries_examined: int
    queries_accepted: int
    provenance_sentences: int
    created: int
    updated: int
    skipped: int
    oracle_judgments: int
    slot_positions: int
    examples: list[dict]


class GrammarMiner:
    def __init__(self, db: Database, membership: LatentMembershipModel | None = None) -> None:
        self.db, self.membership = db, membership

    def mine(self, limit: int = 100, min_slots: int = 1, max_slots: int = 4,
             max_sentence_length: int = 30, seed: int = 42,
             replaceability_probes: int = 40, candidate_limit: int | None = None,
             learn_queries: bool = False, steps_per_query: int = 8,
             progress: bool = False) -> GrammarMiningSummary:
        # Kept in the signature for direct-call compatibility, but mining is
        # deliberately and invariantly zero-oracle.
        if learn_queries:
            raise ValueError("mine-grammars is zero-oracle; use learn-sentence explicitly")
        candidate_limit = candidate_limit or max(limit * 10, limit)
        probes = ([word for word in standard_probe_words(self.db, replaceability_probes, seed)
                   if word in self.membership.model.wi] if self.membership is not None else [])
        candidates = list(self.db.connection.execute(
            """SELECT q.id query_id,q.sentence_id,q.slot_position,s.text source_text,
                      SUM(o.judgment=1 AND o.oracle='provenance') provenance_valid,
                      SUM(o.judgment=1 AND o.oracle<>'provenance') alternative_valid,
                      SUM(o.judgment=0) invalid,SUM(o.judgment=2) uncertain,
                      SUM(o.judgment IN (0,1)) binary_support
               FROM queries q JOIN sentences s ON s.id=q.sentence_id
               JOIN observations o ON o.query_id=q.id
               GROUP BY q.id
               HAVING SUM(o.judgment=1 AND o.oracle<>'provenance')>=1
               ORDER BY binary_support DESC,q.id LIMIT ?""", (candidate_limit,)))
        accepted: dict[int, list[tuple[object, dict]]] = {}
        bar = tqdm(total=len(candidates), desc="Supported queries", unit="query",
                   disable=not progress, dynamic_ncols=True)
        for row in candidates:
            evidence = self._openness(row, probes)
            if evidence["classification"] == "open":
                accepted.setdefault(int(row["sentence_id"]), []).append((row, evidence))
            bar.update(1)
            bar.set_postfix(accepted=sum(map(len, accepted.values())),
                            sentences=len(accepted), created=0, updated=0, skipped=0,
                            refresh=False)
        created = updated = skipped = 0
        examples = []
        for sentence_id, open_queries in sorted(accepted.items()):
            if created + updated >= limit:
                skipped += len(accepted) - created - updated
                break
            sentence = open_queries[0][0]
            tokens = list(self.db.connection.execute(
                "SELECT * FROM sentence_tokens WHERE sentence_id=? ORDER BY position", (sentence_id,)))
            if len(tokens) > max_sentence_length:
                skipped += 1
                continue
            open_by_position = {int(row["slot_position"]): (int(row["query_id"]), evidence)
                                for row, evidence in open_queries}
            if not min_slots <= len(open_by_position) <= max_slots:
                skipped += 1
                continue
            elements = []
            for token in tokens:
                position = int(token["position"])
                if position in open_by_position:
                    query_id, evidence = open_by_position[position]
                    elements.append((position, "slot", None, query_id,
                                     int(token["word_id"]), evidence))
                else:
                    elements.append((position, "literal", str(token["literal"]), None, None,
                                     {"classification": "literal", "reason": "query not proven open"}))
            existing = self.db.connection.execute(
                "SELECT id FROM grammars WHERE sentence_id=? ORDER BY id LIMIT 1",
                (sentence_id,)).fetchone()
            with self.db.transaction():
                if existing is None:
                    cursor = self.db.connection.execute(
                        """INSERT INTO grammars(sentence_id,source_text,induction_version,metadata_json)
                           VALUES (?,?,?,?)""", (sentence_id, sentence["source_text"], INDUCTION_VERSION,
                            json.dumps({"seed": seed, "probes": len(probes), "semantics": "supported-open-queries"})))
                    grammar_id = int(cursor.lastrowid); created += 1
                else:
                    grammar_id = int(existing["id"]); updated += 1
                    self.db.connection.execute(
                        "UPDATE grammars SET source_text=?,induction_version=?,metadata_json=? WHERE id=?",
                        (sentence["source_text"], INDUCTION_VERSION,
                         json.dumps({"seed": seed, "probes": len(probes),
                         "semantics": "supported-open-queries"}), grammar_id))
                    self.db.connection.execute("DELETE FROM grammar_elements WHERE grammar_id=?", (grammar_id,))
                self.db.connection.executemany(
                    """INSERT INTO grammar_elements(grammar_id,position,kind,literal,query_id,original_word_id,evidence_json)
                       VALUES (?,?,?,?,?,?,?)""",
                    ((grammar_id, pos, kind, literal, query, word, json.dumps(evidence, sort_keys=True))
                     for pos, kind, literal, query, word, evidence in elements))
            if len(examples) < 5:
                examples.append({"grammar_id": grammar_id, "source": sentence["source_text"],
                                 "grammar": format_grammar(elements)})
            bar.set_postfix(accepted=sum(map(len, accepted.values())), sentences=len(accepted),
                            created=created, updated=updated, skipped=skipped, refresh=True)
        bar.close()
        return GrammarMiningSummary(len(candidates), sum(map(len, accepted.values())), len(accepted),
                                    created, updated, skipped, 0,
                                    sum(map(len, accepted.values())), examples)

    def _openness(self, row, probes: Sequence[int]) -> dict:
        query_id = int(row["query_id"])
        predicted = ([estimate.probability_valid for word in probes
                     if (estimate := self.membership.estimate(word, query_id)).probability_valid is not None]
                     if self.membership is not None else [])
        strong = sum(value >= .7 for value in predicted)
        fraction = strong / len(predicted) if predicted else 0.0
        binary = int(row["binary_support"] or 0)
        alternative_valid = int(row["alternative_valid"] or 0)
        classification = "open" if alternative_valid >= 1 and binary >= 2 else "insufficient"
        return {"classification": classification,
                "basis": "direct non-provenance valid substitution",
                "provenance_valid": int(row["provenance_valid"] or 0),
                "alternative_valid": alternative_valid,
                "observed_invalid": int(row["invalid"] or 0),
                "observed_uncertain": int(row["uncertain"] or 0),
                "binary_support": binary, "probe_count": len(predicted),
                "predicted_valid_count": strong, "predicted_valid_fraction": fraction,
                "inference_used_for_acceptance": False}


def format_grammar(elements) -> str:
    pieces = []
    for element in elements:
        kind = element[1] if isinstance(element, tuple) else element["kind"]
        literal = element[2] if isinstance(element, tuple) else element["literal"]
        pieces.append("[SLOT]" if kind == "slot" else str(literal))
    return render_tokens(pieces)


def load_grammar(db: Database, grammar_id: int) -> dict:
    grammar = db.connection.execute("SELECT * FROM grammars WHERE id=?", (grammar_id,)).fetchone()
    if grammar is None:
        raise KeyError(f"unknown grammar {grammar_id}")
    elements = [dict(row) for row in db.connection.execute(
        "SELECT * FROM grammar_elements WHERE grammar_id=? ORDER BY position", (grammar_id,))]
    for element in elements:
        element["evidence"] = json.loads(element.pop("evidence_json"))
    return {**dict(grammar), "metadata": json.loads(grammar["metadata_json"]), "elements": elements,
            "display": format_grammar(elements)}


class ConstraintSearcher:
    def __init__(self, db: Database, membership: LatentMembershipModel) -> None:
        self.db, self.membership = db, membership

    def search(self, word_ids: Sequence[int], positions: dict[int, int] | None = None,
               threshold: float = .5, limit: int = 20) -> list[dict]:
        positions = positions or {}
        grammars = self.db.connection.execute(
            """SELECT g.id,COUNT(*) slots FROM grammars g JOIN grammar_elements e ON e.grammar_id=g.id
               WHERE e.kind='slot' GROUP BY g.id HAVING COUNT(*)>=? ORDER BY g.id""", (len(word_ids),))
        results = []
        for grammar_row in grammars:
            grammar = load_grammar(self.db, int(grammar_row["id"]))
            slots = [element for element in grammar["elements"] if element["kind"] == "slot"]
            domains: dict[int, list[tuple[int, object]]] = {}
            for word in word_ids:
                options = []
                for slot_index, slot in enumerate(slots):
                    if word in positions and int(slot["position"]) != positions[word]:
                        continue
                    estimate = self.membership.estimate(word, int(slot["query_id"]))
                    if estimate.probability_valid is not None and estimate.probability_valid >= threshold:
                        options.append((slot_index, estimate))
                domains[word] = options
            if any(not options for options in domains.values()):
                continue
            ordered_words = sorted(word_ids, key=lambda word: (len(domains[word]), word))
            self._assign(grammar, slots, domains, ordered_words, 0, {}, set(), results, limit)
        return sorted(results, key=lambda item: (-item["score"], item["grammar_id"]))[:limit]

    def _assign(self, grammar, slots, domains, words, index, assigned, used, results, limit):
        if index == len(words):
            tokens, details, score = [], [], 0.0
            slot_assignment = {slot: word for word, slot in assigned.items()}
            for element in grammar["elements"]:
                if element["kind"] == "literal":
                    tokens.append(element["literal"])
                    continue
                slot_index = slots.index(element)
                word_id = slot_assignment.get(slot_index)
                if word_id is None:
                    original = int(element["original_word_id"])
                    if original not in words:
                        word_id = original
                    else:
                        alternatives = self.membership.compatible_words(int(element["query_id"]), limit=20)
                        word_id = next((candidate for candidate, _ in alternatives if candidate not in words), original)
                word = self.db.connection.execute("SELECT text FROM words WHERE id=?", (word_id,)).fetchone()[0]
                estimate = self.membership.estimate(word_id, int(element["query_id"]))
                probability = estimate.probability_valid or 1e-9
                tokens.append(str(word)); score += math.log(max(1e-9, probability))
                details.append({"position": element["position"], "query_id": element["query_id"],
                                "word_id": word_id, "word": word, "probability_valid": probability,
                                "confidence": estimate.confidence, "source": estimate.source.value})
            results.append({"grammar_id": grammar["id"], "sentence": render_tokens(tokens),
                            "assignments": details, "score": score})
            return
        word = words[index]
        for slot_index, _estimate in domains[word]:
            if slot_index in used:
                continue
            assigned[word] = slot_index; used.add(slot_index)
            self._assign(grammar, slots, domains, words, index + 1, assigned, used, results, limit)
            used.remove(slot_index); assigned.pop(word)
