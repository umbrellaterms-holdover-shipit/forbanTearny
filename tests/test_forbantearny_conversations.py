import json
import tempfile
import unittest
from pathlib import Path

from forbantearny.conversations import (
    Conversation, Message, load_conversations, dump_conversations,
    infer_active_path, filter_to_active_path, split_by_tokens, preprocess_sentences,
    to_tsv, conversation_documents, chunk_documents,
)
from forbantearny.search import build_search_index


class ConversationTests(unittest.TestCase):
    def test_flat_load_and_dump(self):
        record = {'id': 'c', 'source_file': 'synthetic.json', 'extra': 1,
                  'messages': [{'id': 'a', 'author': {'role': 'user'},
                                'content': {'parts': ['Hello', {'text': 'World'}]}}]}
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'input.json'
            path.write_text(json.dumps({'conversations': [record]}), encoding='utf-8')
            conv, = load_conversations(path)
            self.assertEqual(conv.metadata['extra'], 1)
            self.assertEqual(conv.messages[0].content, 'Hello\nWorld')
            self.assertEqual(conv.messages[0].source_file, 'synthetic.json')
            dump_conversations([conv], path)
            self.assertEqual(json.loads(path.read_text(encoding='utf-8')), [conv.to_dict()])

    def test_mapping_and_active_filter(self):
        mapping = {'root': {'id': 'root', 'message': None}}
        for mid, parent, time in [('a', 'root', 1), ('b', 'a', 2), ('c', 'a', 3), ('d', 'b', 4)]:
            mapping[mid] = {'id': mid, 'parent': parent, 'message': {
                'author': {'role': 'user'}, 'content': {'text': mid}, 'create_time': time}}
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'input.json'
            path.write_text(json.dumps({'id': 'c', 'mapping': mapping}), encoding='utf-8')
            conv, = load_conversations(path)
            active, = load_conversations(path, active_only=True)
            self.assertEqual(infer_active_path(conv).message_ids, ['a', 'b', 'd'])
            self.assertEqual([m.id for m in active.messages], ['a', 'b', 'd'])
            self.assertEqual(len(conv.messages), 4)
            self.assertEqual(filter_to_active_path(conv).to_dict(), active.to_dict())

    def test_sentence_chunks_and_search(self):
        conv = Conversation('c', 'Title', [Message('a', 'user', 'Mountain river. Next sentence.', ordinal=0),
                                           Message('b', 'assistant', 'River flows.', ordinal=1)])
        rows = preprocess_sentences([conv])
        self.assertEqual([r.text for r in rows], ['Mountain river.', 'Next sentence.', 'River flows.'])
        self.assertIn('a:s1\tc\ta\tuser', to_tsv(rows))
        chunks = split_by_tokens(conv, max_tokens=4, overlap_messages=0)
        self.assertEqual(len(chunks), 2)
        self.assertEqual(chunk_documents(chunks)[0].metadata['start_ordinal'], 0)
        self.assertEqual(build_search_index(conversation_documents([conv])).search('mountain')[0][0].id, 'a')


if __name__ == '__main__':
    unittest.main()
