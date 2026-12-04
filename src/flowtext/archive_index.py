"""Repair a conversation index bundle into a NEW directory; never alter the source."""
from __future__ import annotations

import argparse
from array import array
from collections import Counter, defaultdict
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import shutil

WORD = re.compile(r"[a-z][a-z0-9_'-]*")


def tokens(text):
    return [word for raw in WORD.findall(text.lower()) if len(word := raw.strip("'")) > 1]


def read_rows(path):
    with path.open(encoding='utf-8') as f:
        return [json.loads(line) for line in f]


def write_rows(path, rows):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open('w', encoding='utf-8', newline='\n') as f:
        for row in rows:
            f.write(json.dumps(row, ensure_ascii=False) + '\n')


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def extend_checkpoint(message, index):
    """Explicit lexical locators for previously unindexed turns (not semantic labels)."""
    text = message['text']
    question = text.count('?')
    interrogative = int(bool(re.match(r'\s*(who|what|when|where|why|how|can|could|would|should|is|are|do|does)\b', text, re.I)))
    request_start = int(bool(re.match(r'\s*(please|explain|describe|tell me|show me|help me)\b', text, re.I)))
    artifact = len(re.findall(r'\b(?:export|dump|convert|file|upload|index)\w*\b|\.(?:md|txt|jsonl?|csv|py|pdf|docx|zip|html)\b', text, re.I))
    profanity = len(re.findall(r'\b(?:fuck\w*|shit\w*|damn\w*|bullshit)\b', text, re.I))
    uppercase = len(re.findall(r'\b[A-Z]{3,}\b', text))
    exclamations = text.count('!')
    kinds = []
    if question or interrogative or request_start:
        kinds.append('question')
    if artifact:
        kinds.append('artifact')
    if profanity >= 2 or uppercase >= 5 or exclamations >= 3:
        kinds.append('profanity_or_emphasis')
    if not kinds:
        return None
    return dict(checkpoint_candidate_index=index, conversation_index=message['conversation_index'],
                turn_index=message['turn_index'], message_index=message['message_index'],
                checkpoint_kinds=kinds, score=round(min(1, .5 + .1 * len(kinds)), 2),
                signals=dict(question_mark_count=question, interrogative_start=interrogative,
                             request_start=request_start, artifact_marker_count=artifact,
                             profanity_count=profanity, uppercase_word_count=uppercase,
                             exclamation_count=exclamations), locator_version='repair-lexical-v1')


def rebuild(source, output):
    source, output = source.resolve(), output.resolve()
    if output.exists():
        raise ValueError(f'Output already exists; choose a new staging directory: {output}')
    if source == output or source in output.parents:
        raise ValueError('Staging directory must be outside the source archive')
    messages = read_rows(source / 'canonical_corpus/messages.jsonl')
    old_turns = read_rows(source / 'locators/turn_index.jsonl')
    conversations = read_rows(source / 'locators/conversation_index.jsonl')
    offsets = read_rows(source / 'canonical_corpus/message_offsets.jsonl')
    stops = set((source / 'terms/stopwords.txt').read_text(encoding='utf-8').splitlines())
    if [m['message_index'] for m in messages] != list(range(len(messages))):
        raise ValueError('Canonical message indexes must be contiguous and ordered')
    indexed = {t['message_index'] for t in old_turns}
    old_by_id = {t['message_index']: t for t in old_turns}
    turns, per_conv = [], defaultdict(list)
    term_turns = defaultdict(lambda: defaultdict(list))
    totals, user_totals, assistant_totals = Counter(), Counter(), Counter()
    for message in messages:
        mid, conv, turn = (message[k] for k in ('message_index', 'conversation_index', 'turn_index'))
        counts = Counter(word for word in tokens(message['text']) if word not in stops)
        if mid in old_by_id:
            old = old_by_id[mid]
            if old['message_id'] != message['message_id'] or old['terms'] != counts:
                raise ValueError(f'Legacy tokenizer or message identity mismatch at {mid}')
        row = {key: message[key] for key in ('conversation_index', 'turn_index', 'message_index', 'message_id', 'role', 'created_time')}
        row['terms'] = dict(sorted(counts.items()))
        turns.append(row)
        per_conv[conv].append(row)
        totals.update(counts)
        if message['role'] == 'user':
            user_totals.update(counts)
        elif message['role'] == 'assistant':
            assistant_totals.update(counts)
        for word in counts:
            term_turns[word][conv].append(turn)
    with (source / 'canonical_corpus/messages.jsonl').open('rb') as corpus:
        if len(offsets) != len(messages):
            raise ValueError('Canonical offsets do not cover the corpus')
        for row in offsets:
            corpus.seek(row['messages_jsonl_start_byte'])
            if json.loads(corpus.read(row['messages_jsonl_byte_length'])) != messages[row['message_index']]:
                raise ValueError('Canonical byte offset mismatch')
    for conv in conversations:
        rows = per_conv[conv['conversation_index']]
        if [t['turn_index'] for t in rows] != list(range(len(rows))):
            raise ValueError('Conversation turns must be contiguous')
        if conv['message_count'] != len(rows) or conv['first_message_index'] != rows[0]['message_index'] or conv['last_message_index'] != rows[-1]['message_index']:
            raise ValueError('Conversation ranges do not match canonical corpus')
    candidates = read_rows(source / 'checkpoints/checkpoint_candidates.jsonl')
    for message in messages:
        if message['message_index'] not in indexed:
            candidate = extend_checkpoint(message, len(candidates))
            if candidate:
                candidates.append(candidate)
    windows = read_rows(source / 'checkpoints/checkpoint_windows.jsonl')
    existing = {(w['conversation_index'], w['window_kind'], w['checkpoint_kind'], w['start_turn_index'], w['end_turn_index']) for w in windows}
    groups = defaultdict(list)
    for candidate in candidates:
        conv = candidate['conversation_index']
        groups[(conv, 'any_kind', 'any_checkpoint')].append(candidate)
        for kind in candidate['checkpoint_kinds']:
            groups[(conv, 'same_kind', kind)].append(candidate)
    for (conv, kind, checkpoint_kind), checkpoints in sorted(groups.items()):
        checkpoints.sort(key=lambda c: c['turn_index'])
        for a, b in zip(checkpoints, checkpoints[1:]):
            key = (conv, kind, checkpoint_kind, a['turn_index'], b['turn_index'])
            if key not in existing:
                windows.append(dict(window_id=f'checkpoint-window-{len(windows):06d}', window_kind=kind, checkpoint_kind=checkpoint_kind,
                                    conversation_index=conv, start_turn_index=a['turn_index'], end_turn_index=b['turn_index'],
                                    start_checkpoint_candidate_index=a['checkpoint_candidate_index'], end_checkpoint_candidate_index=b['checkpoint_candidate_index']))
                existing.add(key)
    output.mkdir(parents=True)
    preserved = ['canonical_corpus/messages.jsonl', 'canonical_corpus/message_metadata.jsonl', 'canonical_corpus/message_offsets.jsonl',
                 'locators/conversation_index.jsonl', 'locators/message_index.jsonl', 'terms/stopwords.txt']
    for name in preserved:
        target = output / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source / name, target)
    write_rows(output / 'locators/turn_index.jsonl', turns)
    spines = []
    for conv, rows in sorted(per_conv.items()):
        counts = Counter()
        for row in rows:
            counts.update(row['terms'])
        spines.append(dict(conversation_index=conv, first_turn_index=rows[0]['turn_index'], last_turn_index=rows[-1]['turn_index'], terms=dict(counts.most_common(120))))
    write_rows(output / 'locators/conversation_spines.jsonl', spines)
    write_rows(output / 'checkpoints/checkpoint_candidates.jsonl', candidates)
    checkpoint_index = [dict(checkpoint_kind=kind, conversation_index=c['conversation_index'], turn_index=c['turn_index'],
                             checkpoint_candidate_index=c['checkpoint_candidate_index'], message_index=c['message_index'], score=c['score'])
                        for c in candidates for kind in c['checkpoint_kinds']]
    checkpoint_index.sort(key=lambda c: (c['checkpoint_kind'], c['conversation_index'], c['turn_index']))
    write_rows(output / 'checkpoints/checkpoint_index.jsonl', checkpoint_index)
    write_rows(output / 'checkpoints/checkpoint_windows.jsonl', windows)
    term_windows = defaultdict(lambda: array('I'))
    (output / 'windows').mkdir(exist_ok=True)
    with (output / 'windows/window_terms.jsonl').open('w', encoding='utf-8', newline='\n') as stream:
        for ordinal, window in enumerate(windows):
            conv, start, end = (window[k] for k in ('conversation_index', 'start_turn_index', 'end_turn_index'))
            counts = Counter()
            for row in per_conv[conv][start:end + 1]:
                counts.update(row['terms'])
            row = {key: window[key] for key in ('window_id', 'conversation_index', 'start_turn_index', 'end_turn_index')}
            row['terms'] = dict(sorted(counts.items()))
            stream.write(json.dumps(row, ensure_ascii=False) + '\n')
            for word, count in counts.items():
                term_windows[word].extend((ordinal, count))
    term_index, turn_record, window_record = [], 0, 0
    with (output / 'terms/term_turn_occurrences.jsonl').open('w', encoding='utf-8', newline='\n') as tf, (output / 'terms/term_window_occurrences.jsonl').open('w', encoding='utf-8', newline='\n') as wf:
        for word in sorted(totals):
            by_conv, window_hits = term_turns[word], term_windows[word]
            term_index.append(dict(term=word, total_count=totals[word], conversation_count=len(by_conv), user_count=user_totals[word], assistant_count=assistant_totals[word],
                                   turn_occurrences_start_record=turn_record, turn_occurrences_record_count=len(by_conv),
                                   window_occurrences_start_record=window_record, window_occurrences_record_count=len(window_hits)//2))
            for conv, indexes in sorted(by_conv.items()):
                tf.write(json.dumps(dict(term=word, conversation_index=conv, turns=indexes)) + '\n')
                turn_record += 1
            for pos in range(0, len(window_hits), 2):
                wf.write(json.dumps(dict(term=word, window_id=windows[window_hits[pos]]['window_id'], count=window_hits[pos+1])) + '\n')
                window_record += 1
    write_rows(output / 'terms/term_index.jsonl', term_index)
    stats = dict(conversation_count=len(conversations), message_count=len(messages), term_count_after_stopwords=len(totals), stopword_count=len(stops),
                 checkpoint_candidate_count=len(candidates), checkpoint_index_record_count=len(checkpoint_index), checkpoint_window_count=len(windows))
    manifest = json.loads((source / 'build/source_manifest.json').read_text(encoding='utf-8'))
    manifest.update(stats)
    manifest.update(repaired_at=datetime.now(timezone.utc).isoformat(), repair_version='full-corpus-v1',
                    previous_indexed_message_count=len(old_turns), corpus_sha256=digest(source / 'canonical_corpus/messages.jsonl'),
                    repair_notes='Full corpus term indexes rebuilt with a tokenizer verified against every legacy turn. Existing stopwords, checkpoints, and window IDs preserved. Previously unindexed turns use documented repair-lexical-v1 checkpoint rules.')
    write_json(output / 'build/source_manifest.json', manifest)
    rules = json.loads((source / 'checkpoints/checkpoint_locator_rules.json').read_text(encoding='utf-8'))
    rules['repair-lexical-v1'] = dict(applies_to='Previously unindexed messages only; original candidates and window IDs retained.',
        tokenizer="lowercase [a-z][a-z0-9_'-]*; strip enclosing apostrophes; minimum length 2; retain original stopword list",
        question='Any ?; or leading who/what/when/where/why/how/can/could/would/should/is/are/do/does; or please/explain/describe/tell me/show me/help me.',
        artifact='Word beginning export/dump/convert/file/upload/index; or .md/.txt/.json/.jsonl/.csv/.py/.pdf/.docx/.zip/.html.',
        profanity_or_emphasis='At least 2 fuck*/shit*/damn*/bullshit tokens, 5 uppercase words of length >=3, or 3 exclamation marks.',
        score='min(1, 0.5 + 0.1 * number_of_checkpoint_kinds); no semantic ranking',
        windows='Inclusive consecutive checkpoint intervals, both any-kind and same-kind; conversations without markers use adjacent-turn retrieval.')
    write_json(output / 'checkpoints/checkpoint_locator_rules.json', rules)
    report = dict(stats, checkpoint_kind_counts=dict(Counter(c['checkpoint_kind'] for c in checkpoint_index)), repair_version='full-corpus-v1')
    write_json(output / 'checkpoints/checkpoint_discovery_report.json', report)
    readme = (source / 'README.md').read_text(encoding='utf-8').split('## Build stats')[0]
    readme += '## Repaired build stats\n\n' + '\n'.join(f'- {key}: {value}' for key, value in stats.items())
    readme += '\n\nFull message-store coverage restored. Original text, metadata, offsets, conversation IDs, stopwords, and existing checkpoint/window IDs are preserved. New checkpoint detection uses the explicit lexical rules in `checkpoints/checkpoint_locator_rules.json`; the original builder was not included. The legacy 1,000 stopwords still exclude frequent concepts such as "memory".\n'
    (output / 'README.md').write_text(readme, encoding='utf-8')
    for name in preserved:
        if digest(source / name) != digest(output / name):
            raise ValueError(f'Preserved file changed: {name}')
    print(json.dumps(dict(output=str(output), **stats, turn_posting_records=turn_record, window_posting_records=window_record), indent=2))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args(argv)
    rebuild(args.source, args.output)


if __name__ == '__main__':
    main()
