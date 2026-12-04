"""Validate repaired index joins and counts independently of the rebuild writer."""
import argparse
from array import array
from collections import Counter, defaultdict
import json
from pathlib import Path

from flowtext.archive_index import digest, read_rows, tokens


def validate(root):
    messages = read_rows(root / 'canonical_corpus/messages.jsonl')
    turns = read_rows(root / 'locators/turn_index.jsonl')
    conversations = read_rows(root / 'locators/conversation_index.jsonl')
    stopwords = set((root / 'terms/stopwords.txt').read_text(encoding='utf-8').splitlines())
    assert len(messages) == len(turns)
    by_turn = {}
    expected_turns = defaultdict(lambda: defaultdict(list))
    totals, users, assistants = Counter(), Counter(), Counter()
    for message, turn in zip(messages, turns):
        assert all(message[k] == turn[k] for k in ('message_index', 'message_id', 'conversation_index', 'turn_index', 'role', 'created_time'))
        counts = Counter(word for word in tokens(message['text']) if word not in stopwords)
        assert counts == turn['terms']
        by_turn[(turn['conversation_index'], turn['turn_index'])] = turn
        totals.update(counts)
        if turn['role'] == 'user': users.update(counts)
        if turn['role'] == 'assistant': assistants.update(counts)
        for word in counts: expected_turns[word][turn['conversation_index']].append(turn['turn_index'])
    with (root / 'canonical_corpus/messages.jsonl').open('rb') as stream:
        for offset in read_rows(root / 'canonical_corpus/message_offsets.jsonl'):
            stream.seek(offset['messages_jsonl_start_byte'])
            assert json.loads(stream.read(offset['messages_jsonl_byte_length'])) == messages[offset['message_index']]
    for conversation in conversations:
        cid = conversation['conversation_index']
        selected = messages[conversation['first_message_index']:conversation['last_message_index'] + 1]
        assert len(selected) == conversation['message_count']
        assert all(m['conversation_index'] == cid and m['conversation_id'] == conversation['conversation_id'] for m in selected)
    candidates = read_rows(root / 'checkpoints/checkpoint_candidates.jsonl')
    for ordinal, c in enumerate(candidates):
        assert c['checkpoint_candidate_index'] == ordinal
        assert by_turn[(c['conversation_index'], c['turn_index'])]['message_index'] == c['message_index']
    windows = read_rows(root / 'checkpoints/checkpoint_windows.jsonl')
    expected_windows = defaultdict(lambda: array('I'))
    with (root / 'windows/window_terms.jsonl').open(encoding='utf-8') as stream:
        for ordinal, window in enumerate(windows):
            assert window['window_id'] == f'checkpoint-window-{ordinal:06d}'
            for side in ('start', 'end'):
                c = candidates[window[f'{side}_checkpoint_candidate_index']]
                assert c['conversation_index'] == window['conversation_index'] and c['turn_index'] == window[f'{side}_turn_index']
            counts = Counter()
            for turn in range(window['start_turn_index'], window['end_turn_index'] + 1):
                counts.update(by_turn[(window['conversation_index'], turn)]['terms'])
            stored = json.loads(next(stream))
            assert stored['window_id'] == window['window_id'] and stored['terms'] == counts
            for word, count in counts.items(): expected_windows[word].extend((ordinal, count))
        assert not stream.read()
    ti = read_rows(root / 'terms/term_index.jsonl')
    assert [row['term'] for row in ti] == sorted(totals)
    turn_record, window_record = 0, 0
    with (root / 'terms/term_turn_occurrences.jsonl').open(encoding='utf-8') as tf, (root / 'terms/term_window_occurrences.jsonl').open(encoding='utf-8') as wf:
        for term in ti:
            word = term['term']
            assert term['total_count'] == totals[word] and term['user_count'] == users[word] and term['assistant_count'] == assistants[word]
            assert term['conversation_count'] == len(expected_turns[word])
            assert term['turn_occurrences_start_record'] == turn_record and term['turn_occurrences_record_count'] == len(expected_turns[word])
            for conv, indexes in sorted(expected_turns[word].items()):
                assert json.loads(next(tf)) == dict(term=word, conversation_index=conv, turns=indexes)
                turn_record += 1
            values = expected_windows[word]
            assert term['window_occurrences_start_record'] == window_record and term['window_occurrences_record_count'] == len(values)//2
            for pos in range(0, len(values), 2):
                assert json.loads(next(wf)) == dict(term=word, window_id=windows[values[pos]]['window_id'], count=values[pos+1])
                window_record += 1
        assert not tf.read() and not wf.read()
    manifest = json.loads((root / 'build/source_manifest.json').read_text(encoding='utf-8'))
    assert manifest['message_count'] == len(messages) and manifest['corpus_sha256'] == digest(root / 'canonical_corpus/messages.jsonl')
    print(f'PASS: {len(messages)} messages, {len(conversations)} conversations, {len(ti)} terms, {len(windows)} windows, {turn_record} turn postings, {window_record} window postings; all offsets, references and counts verified.')


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root', type=Path)
    validate(parser.parse_args(argv).root)


if __name__ == '__main__':
    main()
