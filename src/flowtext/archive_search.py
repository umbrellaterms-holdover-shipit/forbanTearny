"""Read the existing conversation bundle's term postings and bounded message windows."""
from __future__ import annotations

import json
import re
from collections import defaultdict
from datetime import datetime, timezone
from functools import lru_cache
from pathlib import Path

DEFAULT_ARCHIVE = Path(r"C:\Users\Admin\Downloads\Proton Backup 2026-07-11T18-06-40-239Z\indexed_conversations_6_11_26\new_conversation_indexes")
MAX_LIMIT = 8
MAX_QUERY_LENGTH = 500
MAX_TERMS = 24
MAX_MESSAGE_CHARS = 900
MAX_OUTPUT_CHARS = 50_000
TOKEN = re.compile(r"[a-z][a-z0-9_'-]*", re.I)
FILES = (
    'terms/term_index.jsonl', 'terms/term_turn_occurrences.jsonl',
    'terms/stopwords.txt', 'locators/turn_index.jsonl',
    'locators/conversation_index.jsonl', 'checkpoints/checkpoint_windows.jsonl',
    'canonical_corpus/message_offsets.jsonl', 'canonical_corpus/messages.jsonl',
)


class ArchiveError(ValueError):
    """Required archive structures cannot be read or do not agree."""


def query_terms(text):
    # Verified against all 7,696 original indexed turns before the full rebuild.
    return list(dict.fromkeys(word for raw in TOKEN.findall(text.lower()) if len(word := raw.strip("'")) > 1))


def records(path):
    with path.open(encoding='utf-8') as stream:
        for line_number, line in enumerate(stream, 1):
            try:
                row = json.loads(line)
                if not isinstance(row, dict):
                    raise ValueError('expected a JSON object')
                yield row
            except (ValueError, TypeError) as exc:
                raise ArchiveError(f'{path}: invalid record {line_number}: {exc}') from exc


def number(row, key):
    value = row[key]
    if type(value) is not int or value < 0:
        raise ArchiveError(f'{key} must be a nonnegative integer')
    return value


@lru_cache(maxsize=2)
def load_indexes(root, signature):
    # signature invalidates this in-memory cache when a required file changes.
    root = Path(root)
    try:
        terms = {}
        for row in records(root / FILES[0]):
            term = row['term']
            if not isinstance(term, str) or term in terms:
                raise ArchiveError('Duplicate or invalid term in term_index.jsonl')
            terms[term] = (number(row, 'turn_occurrences_start_record'), number(row, 'turn_occurrences_record_count'))
        # The bundle's child ranges are record numbers, not byte offsets. Build a
        # transient seek table for the smaller turn-postings file, never a new index on disk.
        posting_offsets = []
        with (root / FILES[1]).open('rb') as stream:
            while True:
                offset = stream.tell()
                if not stream.readline():
                    break
                posting_offsets.append(offset)
        if any(start + count > len(posting_offsets) for start, count in terms.values()):
            raise ArchiveError('Term ranges exceed term_turn_occurrences.jsonl')
        stopwords = set((root / FILES[2]).read_text(encoding='utf-8').splitlines())
        turns = {}
        for row in records(root / FILES[3]):
            key = (number(row, 'conversation_index'), number(row, 'turn_index'))
            if key in turns or not isinstance(row['terms'], dict):
                raise ArchiveError('Duplicate turn or invalid terms in turn_index.jsonl')
            number(row, 'message_index')
            if not isinstance(row['message_id'], str):
                raise ArchiveError('Invalid message ID in turn_index.jsonl')
            if any(not isinstance(k, str) or type(v) is not int or v < 0 for k, v in row['terms'].items()):
                raise ArchiveError('Invalid term counts in turn_index.jsonl')
            turns[key] = row
        conversations = {number(row, 'conversation_index'): row for row in records(root / FILES[4])}
        windows = defaultdict(list)
        for row in records(root / FILES[5]):
            conv = number(row, 'conversation_index')
            start, end = number(row, 'start_turn_index'), number(row, 'end_turn_index')
            if end < start or conv not in conversations or not isinstance(row['window_id'], str):
                raise ArchiveError('Invalid checkpoint window range or conversation')
            if row['window_kind'] == 'any_kind':
                windows[conv].append((start, end, row['window_id']))
        offsets = {}
        corpus_size = (root / FILES[7]).stat().st_size
        for row in records(root / FILES[6]):
            mid = number(row, 'message_index')
            start, length = number(row, 'messages_jsonl_start_byte'), number(row, 'messages_jsonl_byte_length')
            if mid in offsets or not length or start + length > corpus_size:
                raise ArchiveError('Invalid message byte range in message_offsets.jsonl')
            offsets[mid] = (start, length)
        by_conversation = defaultdict(list)
        for (conv, turn), row in turns.items():
            if conv not in conversations or row['message_index'] not in offsets:
                raise ArchiveError('Turn references missing conversation or message offset')
            by_conversation[conv].append(turn)
        bounds = {}
        for conv, indexes in by_conversation.items():
            indexes.sort()
            if indexes != list(range(indexes[0], indexes[-1] + 1)):
                raise ArchiveError('Noncontiguous indexed turns; cannot select reliable context')
            bounds[conv] = (indexes[0], indexes[-1])
        for conv, ranges in windows.items():
            for start, end, _ in ranges:
                if (conv, start) not in turns or (conv, end) not in turns:
                    raise ArchiveError('Checkpoint window references unindexed turns')
        return terms, posting_offsets, stopwords, turns, conversations, windows, offsets, bounds
    except (OSError, UnicodeError, KeyError, TypeError, ValueError) as exc:
        raise ArchiveError(f'Cannot read archive indexes at {root}: {exc}') from exc


def excerpt(text, query_terms):
    if len(text) <= MAX_MESSAGE_CHARS:
        return text
    match = next((m for m in TOKEN.finditer(text) if m.group().lower().strip("'") in query_terms), None)
    start = max(0, (match.start() if match else 0) - 250)
    start = min(start, len(text) - MAX_MESSAGE_CHARS)
    end = start + MAX_MESSAGE_CHARS
    return ('[earlier text omitted]\n' if start else '') + text[start:end] + ('\n[later text omitted]' if end < len(text) else '')


def search_archive(root: Path, query: str, limit: int = 4) -> str:
    try:
        root = root.resolve()
        signature = tuple((p.stat().st_mtime_ns, p.stat().st_size) for p in (root / name for name in FILES))
        terms, posting_offsets, stopwords, turns, conversations, windows, offsets, bounds = load_indexes(str(root), signature)
        requested = query_terms(query)
        if len(requested) > MAX_TERMS:
            raise ArchiveError(f'Query must contain at most {MAX_TERMS} distinct terms.')
        usable = [term for term in requested if term in terms]
        ignored = [term for term in requested if term in stopwords and term not in terms]
        missing = [term for term in requested if term not in terms and term not in stopwords]
        header = [f'QUERY: {query}', f'ROOT: {root}',
                  f'INDEX COVERAGE: {len(turns)} of {len(offsets)} stored messages; {len(bounds)} of {len(conversations)} conversations have indexed turns.',
                  'MATCHING: exact lowercase indexed terms; more distinct terms in a local window rank first. This is not exact-phrase or semantic search.']
        if ignored:
            header.append('UNINDEXED STOPWORDS (ignored): ' + ', '.join(ignored))
        if missing:
            header.append('TERMS NOT IN INDEX: ' + ', '.join(missing))
        if len(turns) < len(offsets):
            header.append('WARNING: search indexes cover only part of this corpus; no full-text fallback is performed.')
        hits = set()
        with (root / FILES[1]).open('rb') as stream:
            for term in usable:
                start, count = terms[term]
                if not count:
                    continue
                stream.seek(posting_offsets[start])
                for _ in range(count):
                    row = json.loads(stream.readline())
                    if row['term'] != term or not isinstance(row['turns'], list):
                        raise ArchiveError(f'Invalid postings for term {term!r}')
                    conv = number(row, 'conversation_index')
                    for turn in row['turns']:
                        if type(turn) is not int or (conv, turn) not in turns or term not in turns[(conv, turn)]['terms']:
                            raise ArchiveError(f'Posting for {term!r} references a missing or inconsistent turn')
                        hits.add((conv, turn))
        candidates = {}
        for conv, hit in sorted(hits):
            available_start, available_end = bounds[conv]
            containing = [w for w in windows[conv] if w[0] <= hit <= w[1]]
            window = min(containing, key=lambda w: (w[1] - w[0], w[0], w[2])) if containing else None
            # Honor checkpoint context, but always include neighbors and cap at five turns.
            start = max(available_start, hit - 2, min(hit - 1, window[0] if window else hit - 1))
            end = min(available_end, hit + 2, max(hit + 1, window[1] if window else hit + 1))
            counts = {term: sum(turns[(conv, t)]['terms'].get(term, 0) for t in range(start, end + 1)) for term in usable}
            matched = [term for term, count in counts.items() if count]
            score = (len(matched), sum(min(count, 3) for count in counts.values()))
            key = (conv, start, end)
            candidates.setdefault(key, (score, matched, window[2] if window else 'adjacent indexed turns'))
        ranked = sorted(candidates.items(), key=lambda item: (-item[1][0][0], -item[1][0][1], *item[0]))
        selected = []
        for (conv, start, end), (_, matched, window_id) in ranked:
            if any(c == conv and start <= e and end >= s for c, s, e, *_ in selected):
                continue
            selected.append((conv, start, end, matched, window_id))
            if len(selected) >= max(1, min(limit, MAX_LIMIT)):
                break
        if not selected:
            return '\n'.join(header + ['', 'No matching indexed turns found.' if usable or missing else 'No searchable indexed terms remain. Try a less frequent, distinctive term.'])
        chunks = header + [f'RESULTS: {len(selected)} (limit {min(limit, MAX_LIMIT)}); excerpts are bounded and may omit text.']
        with (root / FILES[7]).open('rb') as stream:
            for i, (conv, start, end, matched, window_id) in enumerate(selected, 1):
                conversation = conversations[conv]
                chunks += ['', f'--- RESULT {i} ---', f"CONVERSATION: {str(conversation.get('title', '(untitled)'))[:200]} [index={conv}; id={conversation['conversation_id']}]",
                           f'LOCATION: turns {start}-{end}; checkpoint={window_id}', 'MATCHED TERMS: ' + ', '.join(matched)]
                for turn in range(start, end + 1):
                    locator = turns[(conv, turn)]
                    mid = locator['message_index']
                    offset, length = offsets[mid]
                    stream.seek(offset)
                    message = json.loads(stream.read(length))
                    if (message['message_index'] != mid or message['message_id'] != locator['message_id'] or message['conversation_index'] != conv or message['conversation_id'] != conversation['conversation_id'] or message['turn_index'] != turn or not isinstance(message['text'], str)):
                        raise ArchiveError(f'Message identity does not match locator at message_index={mid}')
                    timestamp = message.get('created_time')
                    date = datetime.fromtimestamp(timestamp, timezone.utc).isoformat() if isinstance(timestamp, (int, float)) else 'unknown'
                    chunks += ['', f"{message['role'].title()} (turn={turn}; message_index={mid}; id={message['message_id']}; date={date})",
                               f'LOCATION: canonical_corpus/messages.jsonl bytes {offset}:{offset + length}', excerpt(message['text'], set(usable))]
        text = '\n'.join(chunks)
        if len(text) > MAX_OUTPUT_CHARS:
            suffix = '\n[Output truncated at the 50,000-character limit.]'
            return text[:MAX_OUTPUT_CHARS - len(suffix)] + suffix
        return text
    except (OSError, UnicodeError, KeyError, TypeError, ValueError, OverflowError) as exc:
        raise ArchiveError(f'Archive search failed at {root}: {exc}') from exc
