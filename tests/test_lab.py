import json
import pytest
from character_lab import create_app


@pytest.fixture
def client(tmp_path):
    return create_app({"TESTING": True, "DATA_DIR": str(tmp_path)}).test_client()


def post(client, path, data):
    response = client.post('/api/' + path, json=data)
    assert response.status_code < 300, response.json
    return response.json


def character(client, name='Rose', sources=None):
    return post(client, 'characters', {"name": name, "type": "meta" if sources else "source", "source_ids": sources or []})


def setup_run(client):
    a = character(client)
    q = post(client, 'questions', {"text": "Would you lie?"})
    run = post(client, 'interrogations', {"character_ids": [a['id']], "question_id": q['id']})
    bridge = client.get('/api/bridge/requests/' + run['request_id']).json
    return a, q, bridge


def response_for(a, q, bridge):
    return {"schema_version": 1, "request_id": bridge['id'], "operation": "interrogate", "answers": [{"character_id": a['id'], "question_id": q['id'], "behavior": "I would ask why.", "motivation": "I value honesty.", "classification": "depends"}]}


def test_character_edit_and_question_identity(client):
    a = character(client)
    assert client.patch('/api/characters/' + a['id'], json={"description": "Independent"}).json['description'] == 'Independent'
    q1 = post(client, 'questions', {"text": "Why?"})
    q2 = post(client, 'questions', {"text": "Why?"})
    assert q1['id'] != q2['id']
    assert client.post('/api/characters', json={"name": " "}).status_code == 400


def test_answer_history_and_restart(client):
    a, q, _ = setup_run(client)
    data = {"character_id": a['id'], "question_id": q['id'], "behavior": "Ask why", "motivation": "Curiosity"}
    assert post(client, 'answers', data)['revision'] == 1
    assert post(client, 'answers', data)['revision'] == 2
    restarted = create_app({"DATA_DIR": client.application.config['DATA_DIR']}).test_client()
    assert len(restarted.get('/api/answers').json) == 2


def test_recursive_order_shared_ancestors_cycles_and_reuse(client):
    root = character(client)
    left = character(client, 'Left', [root['id']])
    right = character(client, 'Right', [root['id']])
    top = character(client, 'Top', [left['id'], right['id']])
    q = post(client, 'questions', {"text": "Why?"})
    post(client, 'answers', {"character_id": root['id'], "question_id": q['id'], "behavior": "Wait", "motivation": "Caution"})
    run = post(client, 'interrogations', {"character_ids": [top['id']], "question_id": q['id']})
    payload = client.get('/api/bridge/requests/'+run['request_id']).json['payload']
    order = payload['context']['resolution_order']
    assert order == [root['id'], left['id'], right['id'], top['id']]
    assert root['id'] not in payload['context']['required_answer_ids']
    assert client.post('/api/lineage', json={"destination_id": left['id'], "source_id": top['id']}).status_code == 400
    assert client.patch('/api/characters/'+top['id'], json={"source_ids": []}).status_code == 400


def test_bridge_serialization_validation_retry_and_idempotence(client):
    a, q, bridge = setup_run(client)
    assert json.loads(json.dumps(bridge['payload']))['schema_version'] == 1
    bad = response_for(a, q, bridge)
    bad['answers'][0]['classification'] = 'maybe'
    result = post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": bad})
    assert result[0]['status'] == 'failed'
    assert client.get('/api/answers').json == []
    good = response_for(a, q, bridge)
    assert post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": good})[0]['status'] == 'completed'
    post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": good})
    assert len(client.get('/api/answers').json) == 1
    run = post(client, 'interrogations', {"character_ids": [a['id']], "question_id": q['id']})
    assert client.get('/api/bridge/requests/'+run['request_id']).json['status'] == 'completed'
    regenerated = post(client, 'interrogations', {"character_ids": [a['id']], "question_id": q['id'], "regenerate": True})
    assert client.get('/api/bridge/requests/'+regenerated['request_id']).json['payload']['context']['required_answer_ids'] == [a['id']]


def test_reflection_multiple_proposals_and_equivalence(client):
    a, q, _ = setup_run(client)
    b = character(client, 'Katherine')
    bridge = post(client, 'reflections', {"character_ids": [a['id'], b['id']], "question_id": q['id']})
    raw = {"schema_version": 1, "request_id": bridge['id'], "operation": "reflect", "analysis": "Shared caution, different reasons", "proposals": [{"name": n, "description": "Thoughtful", "source_ids": [a['id'], b['id']]} for n in ['Emma', 'Rebecca']], "equivalences": [{"character_a_id": a['id'], "character_b_id": b['id'], "rationale": "Similar choices"}]}
    result = post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": raw})[0]
    rid = result['reflection_id']
    post(client, f'reflections/{rid}/proposals/0', {"action": "accept"})
    post(client, f'reflections/{rid}/proposals/1', {"action": "reject"})
    reflection = client.get('/api/reflections/'+rid).json
    assert [p['status'] for p in reflection['proposals']] == ['accepted', 'rejected']
    eq = client.get('/api/equivalences').json[0]
    assert eq['status'] == 'proposed'
    assert client.patch('/api/equivalences/'+eq['id'], json={"status": "accepted"}).json['status'] == 'accepted'
    assert len(client.get('/api/characters').json) == 3


def test_malformed_mailbox_and_incorrect_response_id(client):
    from pathlib import Path
    a, q, bridge = setup_run(client)
    path = Path(client.application.config['DATA_DIR']) / 'mailbox' / (bridge['id']+'.response.json')
    path.write_text('{bad json')
    assert post(client, 'bridge/refresh', {})[0]['status'] == 'failed'
    raw = response_for(a, q, bridge)
    raw['request_id'] = a['id']
    assert post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": raw})[0]['status'] == 'failed'
    assert client.get('/api/answers').json == []


def test_partial_response_rejected_before_writes(client):
    a, q, bridge = setup_run(client)
    raw = response_for(a, q, bridge)
    raw['answers'].append({**raw['answers'][0]})
    assert post(client, 'bridge/refresh', {"request_id": bridge['id'], "response": raw})[0]['status'] == 'failed'
    assert client.get('/api/answers').json == []


def test_local_mailbox_file_response(client):
    from pathlib import Path
    a, q, bridge = setup_run(client)
    mailbox = Path(client.application.config['DATA_DIR']) / 'mailbox'
    assert json.loads((mailbox / (bridge['id']+'.request.json')).read_text()) == bridge['payload']
    (mailbox / (bridge['id']+'.response.json')).write_text(json.dumps(response_for(a, q, bridge)))
    assert post(client, 'bridge/refresh', {})[0]['status'] == 'completed'


def test_image_upload_and_uniform_record_shape(client):
    from io import BytesIO
    result = client.post('/api/uploads', data={'file': (BytesIO(b'image fixture'), 'portrait.png')})
    assert result.status_code == 200
    a = character(client)
    assert client.patch('/api/characters/'+a['id'], json={'image_path': result.json['image_path']}).status_code == 200
    assert client.get(result.json['image_path']).data == b'image fixture'
    assert client.post('/api/uploads', data={'file': (BytesIO(b'<script>'), 'bad.svg')}).status_code == 400


@pytest.mark.parametrize('operation', ['reflect', 'synthesize', 'compare'])
def test_reasoning_operations_allow_zero_proposals_and_preserve_analysis(client, operation):
    a, q, _ = setup_run(client)
    bridge = post(client, 'bridge/requests', {'operation': operation, 'character_ids': [a['id']], 'question_id': q['id']})
    result = post(client, 'bridge/refresh', {'request_id': bridge['id'], 'response': {'schema_version': 1, 'request_id': bridge['id'], 'operation': operation, 'analysis': 'No meaningful synthesis found.'}})[0]
    reflection = client.get('/api/reflections/'+result['reflection_id']).json
    assert reflection['proposals'] == []
    assert reflection['analysis'] == 'No meaningful synthesis found.'
