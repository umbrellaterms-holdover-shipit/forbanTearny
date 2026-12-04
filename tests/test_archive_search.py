import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch, Mock

from flask import Flask
from flowtext.archive_search import load_indexes
from flowtext.web.transforms import register_transforms


class ArchiveSearchTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.addCleanup(load_indexes.cache_clear)
        self.root = Path(self.temp.name)
        for directory in ('terms', 'locators', 'checkpoints', 'canonical_corpus'):
            (self.root / directory).mkdir()
        messages, turns, offsets, conversations, windows = [], [], [], [], []
        alpha, beta = [], []
        with (self.root / 'canonical_corpus/messages.jsonl').open('wb') as f:
            for conv in range(10):
                conversations.append(dict(conversation_index=conv, conversation_id=f'c{conv}', title=f'Conversation {conv}'))
                windows.append(dict(window_id=f'w{conv}', window_kind='any_kind', conversation_index=conv, start_turn_index=0, end_turn_index=2))
                for turn in range(3):
                    mid = len(messages)
                    text = ['Question before the matching answer?', ('alpha beta' if conv == 0 else 'alpha'), 'Following response.'][turn]
                    counts = ({'alpha':1, 'beta':1} if conv == 0 else {'alpha':1}) if turn == 1 else {}
                    msg = dict(message_index=mid, message_id=f'm{mid}', conversation_index=conv, conversation_id=f'c{conv}', turn_index=turn, role='user' if turn == 0 else 'assistant', created_time=1700000000, text=text)
                    raw = (json.dumps(msg) + '\n').encode()
                    offsets.append(dict(message_index=mid, messages_jsonl_start_byte=f.tell(), messages_jsonl_byte_length=len(raw)))
                    f.write(raw)
                    messages.append(msg)
                    turns.append({**{k:v for k,v in msg.items() if k not in ('text', 'conversation_id')}, 'terms':counts})
                alpha.append(dict(term='alpha', conversation_index=conv, turns=[1]))
            beta.append(dict(term='beta', conversation_index=0, turns=[1]))
        self.rows('terms/term_index.jsonl', [dict(term='alpha', turn_occurrences_start_record=0, turn_occurrences_record_count=10), dict(term='beta', turn_occurrences_start_record=10, turn_occurrences_record_count=1)])
        self.rows('terms/term_turn_occurrences.jsonl', alpha + beta)
        self.rows('locators/turn_index.jsonl', turns)
        self.rows('locators/conversation_index.jsonl', conversations)
        self.rows('checkpoints/checkpoint_windows.jsonl', windows)
        self.rows('canonical_corpus/message_offsets.jsonl', offsets)
        (self.root / 'terms/stopwords.txt').write_text('memory\nthe\n', encoding='utf-8')
        self.app = Flask(__name__)
        register_transforms(self.app)
        self.client = self.app.test_client()

    def rows(self, name, rows):
        (self.root / name).write_text(''.join(json.dumps(row) + '\n' for row in rows), encoding='utf-8')

    def search(self, **inputs):
        return self.client.post('/transform/archive-search', json={'inputs':{'root':str(self.root), 'query':'alpha', **inputs}})

    def test_ranking_and_local_context(self):
        result = self.search(query='ALPHA beta', limit='2')
        self.assertEqual(result.status_code, 200)
        text = result.json['outputs']['text']
        self.assertEqual(text.count('--- RESULT'), 2)
        self.assertLess(text.index('CONVERSATION: Conversation 0'), text.index('CONVERSATION: Conversation 1'))
        self.assertIn('Question before the matching answer?', text)
        self.assertIn('Following response.', text)
        self.assertIn('MATCHED TERMS: alpha, beta', text)
        self.assertIn('canonical_corpus/messages.jsonl bytes', text)

    def test_bounded_results(self):
        text = self.search(limit='9999').json['outputs']['text']
        self.assertEqual(text.count('--- RESULT'), 8)
        self.assertLess(len(text), 60000)
        self.assertEqual(self.search(limit='1').json['outputs']['text'].count('--- RESULT'), 1)

    def test_stopwords_and_no_matches(self):
        text = self.search(query='memory alpha').json['outputs']['text']
        self.assertIn('UNINDEXED STOPWORDS (ignored): memory', text)
        self.assertIn('No searchable indexed terms remain', self.search(query='the').json['outputs']['text'])
        self.assertIn('No matching indexed turns found', self.search(query='nonexistent').json['outputs']['text'])

    def test_invalid_inputs(self):
        for fields in ({'query':''}, {'query':None}, {'query':[]}, {'query':'123'}, {'query':'x'*501}, {'limit':'0'}, {'limit':'-1'}, {'limit':'2.5'}, {'limit':3}, {'root':str(self.root/'missing')}, {'root':'\x00'}):
            with self.subTest(fields=fields):
                self.assertEqual(self.search(**fields).status_code, 400)
        for body in (None, [], {}, {'inputs':[]}):
            self.assertEqual(self.client.post('/transform/archive-search', json=body).status_code, 400)

    def test_missing_and_malformed_structures(self):
        path = self.root/'terms/term_index.jsonl'
        original=path.read_text()
        path.unlink()
        self.assertEqual(self.search().status_code,500)
        path.write_text('not json\n')
        self.assertIn('invalid record', self.search().json['error'])
        path.write_text(original)
        self.rows('terms/term_turn_occurrences.jsonl', [dict(term='wrong',conversation_index=0,turns=[1])]*11)
        self.assertIn('Invalid postings', self.search().json['error'])

    def test_message_identity_verified(self):
        self.rows('canonical_corpus/message_offsets.jsonl', [dict(message_index=i, messages_jsonl_start_byte=0, messages_jsonl_byte_length=1) for i in range(30)])
        self.assertEqual(self.search().status_code,500)

    def test_existing_filesearch(self):
        vault=self.root/'vault';vault.mkdir();(vault/'note.md').write_text('A distinctive needle in a note.')
        result=self.client.post('/transform/filesearch',json={'inputs':{'root':str(vault),'query':'needle'}})
        self.assertEqual(result.status_code,200)
        self.assertIn('distinctive needle',result.json['outputs']['text'])

    def test_existing_llm_without_network(self):
        response=Mock();response.json.return_value={'choices':[{'message':{'content':'mock reply'}}]}
        with patch('flowtext.web.transforms.KEY_FILE') as key, patch('flowtext.web.transforms.requests.post',return_value=response) as post:
            key.exists.return_value=True;key.read_text.return_value='test-key'
            result=self.client.post('/transform/llm',json={'inputs':{'model':'test','prompt':'Hello {{ name }}','name':'world'}})
            self.assertEqual(result.json['outputs']['text'],'mock reply')
            self.assertEqual(post.call_args.kwargs['json']['messages'][0]['content'],'Hello world')


if __name__=='__main__': unittest.main()
