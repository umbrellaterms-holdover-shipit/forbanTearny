import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError

from forbantearny.llm import OpenRouterClient, OpenRouterError, prepare, complete
from forbantearny.llm import openrouter


class TestLLM(unittest.TestCase):
    def test_prepare_offline(self):
        with patch.object(openrouter.request, 'urlopen', side_effect=AssertionError('network')):
            _, endpoint, body = prepare('hello', model='test/model', system='rules', max_tokens=12)
        self.assertEqual(endpoint, '/chat/completions')
        self.assertEqual(body['messages'][0]['content'], 'rules')
        self.assertEqual(body['max_tokens'], 12)

    def test_wire_formats(self):
        for wire, endpoint, field in [('openai-responses', '/responses', 'max_output_tokens'),
                                       ('anthropic-messages', '/messages', 'max_tokens')]:
            _, path, body = prepare('hello', model='test/model', system='rules', wire_format=wire, max_tokens=8)
            self.assertEqual(path, endpoint)
            self.assertEqual(body[field], 8)
            self.assertEqual(body.get('instructions', body.get('system')), 'rules')

    def test_complete_mock_http(self):
        client = OpenRouterClient(api_key='fake-test')
        response = {'choices': [{'message': {'content': 'reply'}}], 'usage': {'cost': 0}}
        with patch.object(openrouter.request, 'urlopen', return_value=io.BytesIO(json.dumps(response).encode())) as send:
            result = complete('hello', model='test/model', client=client)
        self.assertEqual(result['text'], 'reply')
        self.assertEqual(result['raw'], response)
        req = send.call_args.args[0]
        self.assertEqual(json.loads(req.data)['model'], 'test/model')
        self.assertEqual(req.get_header('Authorization'), 'Bearer fake-test')
        self.assertNotIn('fake-test', repr(client.config))

    def test_stream(self):
        client = OpenRouterClient(api_key='fake-test')
        raw = b'data: {"choices":[{"delta":{"content":"a"}}]}\n\ndata: [DONE]\n'
        with patch.object(openrouter.request, 'urlopen', return_value=io.BytesIO(raw)):
            chunks = list(client.chat_completion(model='test/model', messages=[], stream=True))
        self.assertEqual([openrouter.stream_delta_text(c) for c in chunks], ['a'])

    def test_http_error(self):
        client = OpenRouterClient(api_key='fake-test')
        err = HTTPError('https://example.invalid', 429, 'limit', {}, io.BytesIO(b'{"error":{"message":"limited"}}'))
        with patch.object(openrouter.request, 'urlopen', side_effect=err):
            with self.assertRaises(OpenRouterError) as cm:
                complete('hello', model='test/model', client=client)
        self.assertEqual(cm.exception.status, 429)

    def test_key_config(self):
        with tempfile.TemporaryDirectory() as d, patch.dict('os.environ', {}, clear=True):
            root = Path(d)
            (root / 'config.toml').write_text('[llm]\nkey_file="custom.key"\n')
            (root / 'custom.key').write_text('local-test')
            self.assertEqual(OpenRouterClient(root=root).config.api_key, 'local-test')
            with patch.dict('os.environ', {'OPENROUTER_API_KEY': 'env-test'}):
                self.assertEqual(OpenRouterClient(root=root).config.api_key, 'env-test')
                self.assertEqual(OpenRouterClient(root=root, api_key='explicit').config.api_key, 'explicit')

    def test_missing_key_no_network(self):
        client = OpenRouterClient(api_key='')
        with patch.object(openrouter.request, 'urlopen') as send, self.assertRaises(OpenRouterError):
            complete('hello', model='test/model', client=client)
        send.assert_not_called()

    def test_legacy_adapter(self):
        from apexdev.llm.openrouter import OpenRouterClient as Legacy, payload_for_wire_format
        with tempfile.TemporaryDirectory() as d, patch.dict('os.environ', {'OPENROUTER_API_KEY': 'ignored'}):
            p = Path(d) / 'key'
            p.write_text('legacy-test')
            client = Legacy(api_key_file=p)
            self.assertEqual(client.config.api_key, 'legacy-test')
            self.assertEqual(client.config.title, 'apex-dev')
            self.assertIsInstance(client, OpenRouterClient)
            self.assertIs(payload_for_wire_format, openrouter.payload_for_wire_format)

if __name__ == '__main__':
    unittest.main()
