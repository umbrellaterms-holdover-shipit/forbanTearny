import json
import tempfile
import unittest
from pathlib import Path

from forbantearny.analytics import (
    type_token_ratio, moving_ttr, top_terms, role_counts, role_token_counts,
    daily_role_tokens, conversation_output_trend, corpus_payload, write_trend_svg,
)
from forbantearny.conversations import (
    Conversation, Message, dedupe_messages, preprocess_file, extract_code_windows,
)
from forbantearny.language.text import normalize_text, normalise_text, normalize_role, normalize_title
from forbantearny.code_inspection import detect_code_signal, extract_snippets


class AnalyticsTests(unittest.TestCase):
    def test_lexical_and_role_metrics(self):
        self.assertEqual(type_token_ratio('Cat CAT dog'), 2 / 3)
        self.assertEqual(moving_ttr(['cat cat', 'dog'], 2), [0.5, 2 / 3])
        self.assertEqual(top_terms('The cat cat dog'), [('cat', 2), ('dog', 1)])
        conv = Conversation('c', messages=[Message('a', 'user', 'cat cat', create_time=86400),
                                          Message('b', 'assistant', 'dog', create_time=86401)])
        self.assertEqual(role_counts([conv]), {'user': 1, 'assistant': 1})
        self.assertEqual(role_token_counts([conv]), {'user': 2, 'assistant': 1})
        self.assertEqual(daily_role_tokens([conv]), {'1': {'user': 2, 'assistant': 1}})
        self.assertEqual(corpus_payload([conv]), {'c': 3.5})
        self.assertEqual(conversation_output_trend(conv, 2)[1].rolling_user, 1)

    def test_normalization_policies_and_dedupe(self):
        self.assertEqual(normalize_text(' Ａ  B\r\n C '), 'A B\nC')
        self.assertEqual(normalise_text(' Ａ  B\r\n C 【123†L1-L2】'), 'Ａ B C')
        self.assertEqual(normalize_role(' Human '), 'user')
        self.assertEqual(normalize_title('A!'), 'A')
        conv = Conversation('c', messages=[Message('a', 'user', 'same'), Message('b', 'user', 'same')])
        result = dedupe_messages([conv])
        self.assertEqual(result.dropped_message_ids, [])
        self.assertEqual(len(conv.messages), 2)
        self.assertEqual([m.id for m in result.conversations[0].messages], ['a', 'b'])
        with tempfile.TemporaryDirectory() as root:
            p = Path(root) / 'input.json'
            p.write_text(json.dumps({'id': 'c', 'messages': [{'id': 'a', 'role': 'Human', 'text': ' A  B '}, {'id': 'b', 'role': 'user', 'text': 'A B'}]}))
            self.assertEqual(preprocess_file(p).dropped_message_ids, [])
            self.assertEqual(preprocess_file(p).conversations[0].messages[0].content, ' A  B ')
            self.assertEqual(preprocess_file(p, normalize=True).conversations[0].messages[0].content, 'A B')
            self.assertEqual(len(preprocess_file(p, dedupe=False).conversations[0].messages), 2)

    def test_code_and_chart(self):
        text = '```python\nimport os\n```'
        self.assertTrue(detect_code_signal(text).has_fence)
        self.assertEqual(extract_snippets(text)[0].language, 'python')
        conv = Conversation('c', messages=[Message('a', 'user', 'hello'), Message('b', 'assistant', text)])
        window, = extract_code_windows([conv], radius=1)
        self.assertEqual(window.center_message_id, 'b')
        self.assertEqual([m.id for m in window.messages], ['a', 'b'])
        with tempfile.TemporaryDirectory() as root:
            self.assertIn('polyline', write_trend_svg([1, 2], Path(root) / 'out.svg').read_text())


if __name__ == '__main__':
    unittest.main()
