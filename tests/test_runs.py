import json
import time
import unittest
from threading import Event, Lock
from unittest.mock import patch
from flask import Flask, jsonify, request
from flowtext.dags.executor import execute_graph
from flowtext.web.routes import register_routes
from flowtext.web.transforms import register_transforms

class RunTests(unittest.TestCase):
    def setUp(self):
        self.app = Flask(__name__)
        register_routes(self.app)
        register_transforms(self.app)
        self.app.add_url_rule('/test/echo', view_func=lambda: jsonify(outputs={'text': request.json['inputs']['input']}), methods=['POST'])
        self.app.add_url_rule('/test/inspect', endpoint='inspect', view_func=lambda: jsonify(outputs={'text': json.dumps(request.json['inputs'], sort_keys=True)}), methods=['POST'])
        self.app.add_url_rule('/test/fail', endpoint='fail', view_func=lambda: (jsonify(error='Expected failure'), 422), methods=['POST'])
        self.graph = {'nodes': [{'id':'i','type':'input','data':{'interface':'i','field':'value','value':'A & <B>\nnext','persist':False}}, {'id':'t','type':'transform','data':{'endpoint':'/test/echo'}}, {'id':'o','type':'output','data':{'interface':'o'}}], 'edges':[{'id':'a','source':'i','sourceHandle':'value','target':'t','targetHandle':'input'}, {'id':'b','source':'t','sourceHandle':'text','target':'o','targetHandle':'value'}]}
    def events(self):
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            response = self.app.test_client().post('/api/run/stream', json=self.graph)
            return [json.loads(line) for line in response.data.splitlines()]
    def test_success_and_edge_text_survives_input_clear(self):
        events = self.events()
        self.assertEqual(events[0], {'type':'node-start','nodeId':'i'})
        result = events[-1]
        self.assertEqual(result['status'], 200)
        self.assertEqual(result['updates']['i']['value'], '')
        self.assertEqual(result['edgeValues'], {'a':'A & <B>\nnext','b':'A & <B>\nnext'})
        self.assertEqual(result['updates']['o']['value'], 'A & <B>\nnext')
        self.assertEqual([e['nodeId'] for e in events if e['type']=='node-complete'], ['i','t','o'])
    def test_failure_preserves_partial_progress(self):
        self.graph['nodes'][1]['data']['endpoint']='/test/fail'
        events=self.events()
        self.assertEqual(events[-1]['nodeId'], 't')
        self.assertEqual(events[-1]['status'], 422)
        self.assertEqual([e['edgeId'] for e in events if e['type']=='edge'], ['a'])
        self.assertEqual([e['nodeId'] for e in events if e['type']=='node-complete'], ['i'])
    def test_cycle(self):
        self.graph['edges'].append({'id':'c','source':'o','target':'i'})
        events=self.events()
        self.assertEqual(len(events), 1)
        self.assertEqual(events[0]['status'],400)
    def test_progress_arrives_before_transform_finishes(self):
        release = Event()
        def slow():
            release.wait(timeout=5)
            return jsonify(outputs={'text':'done'})
        self.app.add_url_rule('/test/slow', view_func=slow, methods=['POST'])
        self.graph['nodes'][1]['data']['endpoint']='/test/slow'
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            response = self.app.test_client().post('/api/run/stream', json=self.graph, buffered=False)
            iterator = iter(response.response)
            try:
                events = []
                while not any(e['type']=='node-start' and e['nodeId']=='t' for e in events):
                    events.append(json.loads(next(iterator)))
                self.assertFalse(release.is_set())
                self.assertFalse(any(e['type']=='result' for e in events))
            finally:
                release.set()
                list(iterator)
    def test_empty_value_is_not_replaced_by_fallback(self):
        self.graph['nodes'][0]['data']['value']=''
        self.graph['edges'][0]['data']={'text':'fallback'}
        self.assertEqual(self.events()[-1]['edgeValues']['a'],'')

    def test_independent_nodes_execute_in_parallel(self):
        active = 0
        maximum = 0
        lock = Lock()
        def slow_parallel():
            nonlocal active, maximum
            with lock:
                active += 1
                maximum = max(maximum, active)
            time.sleep(0.12)
            with lock:
                active -= 1
            return jsonify(outputs={'text': request.json['inputs']['input']})
        self.app.add_url_rule('/test/parallel', endpoint='parallel', view_func=slow_parallel, methods=['POST'])
        graph = {
            'nodes': [
                {'id':'i','type':'input','data':{'interface':'i','field':'value','value':'x'}},
                {'id':'a','type':'transform','data':{'endpoint':'/test/parallel'}},
                {'id':'b','type':'transform','data':{'endpoint':'/test/parallel'}},
                {'id':'o','type':'output','data':{'interface':'result','label':'result'}},
            ],
            'edges': [
                {'id':'ia','source':'i','sourceHandle':'value','target':'a','targetHandle':'input'},
                {'id':'ib','source':'i','sourceHandle':'value','target':'b','targetHandle':'input'},
                {'id':'ao','source':'a','sourceHandle':'text','target':'o','targetHandle':'a'},
                {'id':'bo','source':'b','sourceHandle':'text','target':'o','targetHandle':'b'},
            ],
        }
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            payload, status = execute_graph(graph, self.app.test_client())
        self.assertEqual(status, 200)
        self.assertEqual(maximum, 2)
        self.assertEqual(payload['graphOutputs'], {'result': 'x'})

    def fan_in_graph(self, count=3):
        nodes = [
            {'id': f'i{index}', 'type': 'input', 'data': {'interface': f'i{index}', 'field': 'value', 'value': f'value {index}'}}
            for index in range(1, count + 1)
        ] + [
            {'id': 't', 'type': 'transform', 'data': {'endpoint': '/test/inspect'}},
            {'id': 'o', 'type': 'output', 'data': {'interface': 'result', 'label': 'result'}},
        ]
        edges = [
            {'id': f'e{index}', 'source': f'i{index}', 'sourceHandle': 'value', 'target': 't', 'targetHandle': 'prompt'}
            for index in range(1, count + 1)
        ] + [{'id': 'out', 'source': 't', 'sourceHandle': 'text', 'target': 'o', 'targetHandle': 'value'}]
        return {'nodes': nodes, 'edges': edges}

    def test_single_input_remains_unwrapped(self):
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            payload, status = execute_graph(self.fan_in_graph(1), self.app.test_client())
        self.assertEqual(200, status)
        self.assertEqual({'prompt': 'value 1'}, json.loads(payload['values']['t']['text']))

    def test_two_and_three_way_fan_in_preserve_provenance_and_order(self):
        expected_two = '[SOURCE: i1.value]\nvalue 1\n\n[SOURCE: i2.value]\nvalue 2'
        expected_three = expected_two + '\n\n[SOURCE: i3.value]\nvalue 3'
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            two, _ = execute_graph(self.fan_in_graph(2), self.app.test_client())
            first, _ = execute_graph(self.fan_in_graph(3), self.app.test_client())
            second, _ = execute_graph(self.fan_in_graph(3), self.app.test_client())
        self.assertEqual(expected_two, json.loads(two['values']['t']['text'])['prompt'])
        self.assertEqual(expected_three, json.loads(first['values']['t']['text'])['prompt'])
        self.assertEqual(first['values']['t']['text'], second['values']['t']['text'])

    def test_different_target_ports_remain_independent(self):
        graph = self.fan_in_graph(2)
        graph['edges'][1]['targetHandle'] = 'context'
        with patch('flowtext.dags.executor.registry_entry', return_value=True):
            payload, status = execute_graph(graph, self.app.test_client())
        self.assertEqual(200, status)
        self.assertEqual({'context': 'value 2', 'prompt': 'value 1'}, json.loads(payload['values']['t']['text']))

    def test_llm_prompt_receives_combined_fan_in(self):
        captured = {}
        def fake_openrouter(model, messages):
            captured['model'] = model
            captured['prompt'] = messages[-1]['content']
            return 'ok'
        graph = {
            'nodes': [
                {'id':'model','type':'input','data':{'interface':'model','field':'value','value':'test-model'}},
                {'id':'objective','type':'input','data':{'interface':'objective','field':'value','value':'Objective text'}},
                {'id':'observations','type':'input','data':{'interface':'observations','field':'value','value':'Observation text'}},
                {'id':'llm','type':'transform','data':{'endpoint':'/transform/llm'}},
                {'id':'o','type':'output','data':{'interface':'result','label':'result'}},
            ],
            'edges': [
                {'id':'m','source':'model','sourceHandle':'value','target':'llm','targetHandle':'model'},
                {'id':'a','source':'objective','sourceHandle':'value','target':'llm','targetHandle':'prompt'},
                {'id':'b','source':'observations','sourceHandle':'value','target':'llm','targetHandle':'prompt'},
                {'id':'o','source':'llm','sourceHandle':'text','target':'o','targetHandle':'value'},
            ],
        }
        with patch('flowtext.dags.executor.registry_entry', return_value=True), patch('flowtext.web.transforms.call_openrouter', side_effect=fake_openrouter):
            payload, status = execute_graph(graph, self.app.test_client())
        self.assertEqual(200, status)
        self.assertEqual('test-model', captured['model'])
        self.assertEqual('[SOURCE: objective.value]\nObjective text\n\n[SOURCE: observations.value]\nObservation text', captured['prompt'])
        self.assertEqual('ok', payload['graphOutputs']['result'])

if __name__=='__main__': unittest.main()

