"""Synthetic regressions, not a replacement for the original export fixture."""
import json
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from forbantearny.conversations import (
    Conversation, Message, content_hash, dedupe_messages, preprocess_file,
)


class DeduplicationTests(unittest.TestCase):
    def test_entire_text_hashed(self):
        prefix = 'x' * 1200
        self.assertNotEqual(content_hash(prefix + 'a'), content_hash(prefix + 'b'))
        self.assertNotEqual(content_hash('a\ud800'), content_hash('a'))

    def test_repeated_text_and_branches_remain(self):
        prefix = 'x' * 1200
        root = Message('root', 'user', prefix + 'a')
        messages = [root, Message('b', 'user', prefix + 'b', parent_id='root'),
                    Message('c', 'user', root.content, parent_id='b')]
        conversations = [Conversation('one', messages=messages), Conversation('two', messages=[root])]
        result = dedupe_messages(conversations)
        self.assertEqual(result.conversations, conversations)
        self.assertEqual(result.dropped_message_ids, [])

    def test_exact_duplicate_identity_only(self):
        root = Message('a', 'user', 'hello', metadata={'source': 'test'})
        duplicate = replace(root, ordinal=1)
        conflicting = replace(root, ordinal=2, parent_id='other')
        different_metadata = replace(root, ordinal=3, metadata={'source': 'other'})
        child = Message('b', 'assistant', 'hello', parent_id='a', ordinal=4)
        conv = Conversation('c', messages=[root, duplicate, conflicting, different_metadata, child])
        result = dedupe_messages([conv])
        self.assertEqual(result.conversations[0].messages, [root, conflicting, different_metadata, child])
        self.assertEqual(result.dropped_message_ids, ['a'])
        self.assertEqual(len(conv.messages), 5)

    def test_opt_in_and_order(self):
        msg = {'id': 'a', 'role': 'Human', 'text': '  A   B\n    code'}
        different = dict(msg, text='A B\ncode')
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'input.json'
            path.write_text(json.dumps({'id': 'c', 'title': 'A!', 'messages': [msg, msg, different]}))
            before = path.read_bytes()
            raw = preprocess_file(path)
            self.assertEqual(len(raw.conversations[0].messages), 3)
            self.assertEqual(raw.conversations[0].title, 'A!')
            self.assertEqual(raw.conversations[0].messages[0].content, msg['text'])
            result = preprocess_file(path, dedupe=True, normalize=True)
            self.assertEqual(result.dropped_message_ids, ['a'])
            self.assertEqual(len(result.conversations[0].messages), 2)
            self.assertEqual(result.conversations[0].messages[0].content, 'A B\ncode')
            self.assertEqual(result.conversations[0].messages[1].content, 'A B\ncode')
            self.assertEqual(path.read_bytes(), before)
