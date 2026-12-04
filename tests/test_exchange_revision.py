from uuid import uuid4

from test_lab import client, post, character, setup_run, response_for


def generation(client, **inputs):
    return post(client, 'bridge/requests', {'operation': 'create_characters', 'movie_titles': ['Arrival'], **inputs})


def response(item, **fields):
    return {'schema_version': 1, 'request_id': item['id'], 'operation': item['payload']['operation'], **fields}


def import_many(client, *responses):
    return post(client, 'bridge/import', {'schema_version': 1, 'responses': list(responses)})


def test_mixed_batch_matches_ids_in_reverse_order_and_is_idempotent(client):
    a, q, interrogation = setup_run(client)
    reflection = post(client, 'reflections', {'character_ids': [a['id']], 'question_id': q['id']})
    creation = generation(client, character_names=['Louise Banks'], descriptions='An inquisitive linguist', count=2)
    exported = client.get('/api/bridge/export-pending').json
    assert {r['request_id'] for r in exported['requests']} == {interrogation['id'], reflection['id'], creation['id']}
    assert all(r['response_schema'] and r['instructions'] for r in exported['requests'])
    assert creation['payload']['inputs']['movie_titles'] == ['Arrival']
    assert creation['payload']['inputs']['character_names'] == ['Louise Banks']
    batch = [response(creation, character_proposals=[{'name': 'Louise Banks', 'description': 'A linguist committed to understanding.', 'origin': 'Arrival'}]), response(reflection, summary='Shared curiosity', findings=[{'relationship': 'Questions express a need to understand.', 'behavior': 'Ask before acting', 'motivation': 'Curiosity', 'character_ids': [a['id']]}], proposals=[{'name': 'New voice', 'source_ids': [a['id']], 'relationship': 'Deliberation grows from curiosity.'}]), response_for(a, q, interrogation)]
    report = import_many(client, *batch)
    assert report['imported'] == 3 and report['failed'] == 0
    assert [r['request_id'] for r in report['results']] == [creation['id'], reflection['id'], interrogation['id']]
    assert len(client.get('/api/characters').json) == 1  # all proposals await review
    assert client.get('/api/bridge/export-pending').json['requests'] == []
    repeated = import_many(client, *batch, batch[0])
    assert repeated['duplicates'] == 4 and repeated['imported'] == 0
    assert len(client.get('/api/answers').json) == 1
    assert len(client.get('/api/reflections').json) == 1


def test_partial_failures_do_not_block_valid_items_and_failed_can_retry(client):
    a, q, interrogation = setup_run(client)
    creation = generation(client)
    invalid = response_for(a, q, interrogation)
    invalid['answers'][0]['classification'] = 'maybe'
    valid = response(creation, character_proposals=[{'name': 'Hannah', 'description': 'Thoughtful.'}])
    report = import_many(client, invalid, 'malformed item', {'operation': 'reflect'}, {'request_id': str(uuid4())}, valid, {'request_id': {'malformed': 'ID'}})
    assert report['failed'] == 5 and report['imported'] == 1
    assert [r['index'] for r in report['results']] == list(range(6))
    assert report['results'][-1]['request_id'] is None
    assert client.get('/api/bridge/requests/'+interrogation['id']).json['status'] == 'failed'
    pending = client.get('/api/bridge/export-pending').json['requests']
    assert [r['request_id'] for r in pending] == [interrogation['id']]
    assert not client.get('/api/answers').json
    assert import_many(client, response_for(a, q, interrogation), valid)['imported'] == 1
    assert client.get('/api/bridge/requests/'+interrogation['id']).json['error'] is None


def test_duplicate_same_document_and_invalid_repeat_does_not_corrupt_completion(client):
    a, q, interrogation = setup_run(client)
    good = response_for(a, q, interrogation)
    report = import_many(client, good, good)
    assert [r['status'] for r in report['results']] == ['imported', 'duplicate']
    wrong = {**good, 'operation': 'reflect'}
    assert import_many(client, wrong)['failed'] == 1
    stored = client.get('/api/bridge/requests/'+interrogation['id']).json
    assert stored['status'] == 'completed' and stored['error'] is None
    assert len(client.get('/api/answers').json) == 1


def test_original_request_schema_is_used_not_only_current_model(client):
    a, q, item = setup_run(client)
    repo = client.application.extensions['repository']
    records = repo.read('requests')
    schema = records[0]['payload']['response_schema']
    schema['$defs']['Answer']['properties']['behavior']['minLength'] = 100
    repo.write('requests', records)
    report = import_many(client, response_for(a, q, item))
    assert report['failed'] == 1
    assert 'schema' in report['results'][0]['error'].lower()
    assert client.get('/api/answers').json == []


def test_legacy_v1_response_and_original_analysis_are_preserved(client):
    a, q, _ = setup_run(client)
    item = post(client, 'reflections', {'character_ids': [a['id']], 'question_id': q['id']})
    # Reproduce the pre-revision stored schema, including its closed field set.
    repo = client.application.extensions['repository']
    records = repo.read('requests')
    legacy = next(r for r in records if r['id'] == item['id'])
    schema = legacy['payload']['response_schema']
    for key in ['summary', 'findings', 'character_proposals', 'question_proposals']:
        schema['properties'].pop(key)
    schema['$defs']['Proposal']['properties'].pop('relationship')
    repo.write('requests', records)
    long_analysis = 'Complete original analysis.\n' * 200
    raw = response(item, analysis=long_analysis, proposals=[{'name': 'Emma', 'description': 'An independent voice.', 'principles': 'Retain every principle.', 'explanation': 'Retain the explanation.', 'source_ids': [a['id']]}])
    imported = post(client, 'bridge/refresh', {'request_id': item['id'], 'response': raw})[0]
    assert imported['status'] == 'completed'
    reflection = client.get('/api/reflections/'+imported['reflection_id']).json
    assert reflection['analysis'] == long_analysis
    assert reflection['proposals'][0]['principles'] == 'Retain every principle.'


def test_creation_review_edits_rejection_and_duplicate_guard(client):
    existing = character(client, 'Louise Banks')
    item = generation(client, count=3)
    raw = response(item, character_proposals=[{'name': 'Louise Banks', 'description': 'A linguist.'}, {'name': 'New Character', 'description': 'An independent voice.'}, {'name': 'Rejected candidate'}])
    assert import_many(client, raw)['imported'] == 1
    assert len(client.get('/api/characters').json) == 1
    listed = next(r for r in client.get('/api/requests').json if r['id'] == item['id'])
    assert listed['character_proposals'][0]['name'] != existing['name']  # AI names are replaced locally
    path = f"bridge/requests/{item['id']}/proposals/characters/"
    conflict = client.post('/api/'+path+'0', json={'action': 'accept', 'edits': {'name': 'Louise Bank'}})
    assert conflict.status_code == 409
    assert conflict.json['error']['duplicates'][0]['id'] == existing['id']
    assert len(client.get('/api/characters').json) == 1
    post(client, path+'0', {'action': 'accept', 'edits': {'name': 'Louise Bank'}, 'allow_duplicate': True})
    accepted = post(client, path+'1', {'action': 'accept', 'edits': {'name': 'Edited name', 'description': 'Edited description'}})
    post(client, path+'2', {'action': 'reject'})
    saved = client.get('/api/characters/'+accepted['character_proposals'][1]['character_id']).json
    assert (saved['name'], saved['description'], saved['type']) == ('Edited name', 'Edited description', 'source')
    assert saved['sources'] == []
    assert client.get('/api/bridge/requests/'+item['id']).json['response']['character_proposals'][1]['name'] == 'New Character'
    assert import_many(client, raw)['duplicates'] == 1
    assert len(client.get('/api/characters').json) == 3


def test_duplicate_guard_rechecks_after_accepting_sibling_proposal(client):
    item = generation(client, count=2)
    import_many(client, response(item, character_proposals=[{'name': 'Ellen Ripley'}, {'name': 'ellen ripley'}]))
    path = f"bridge/requests/{item['id']}/proposals/characters/"
    accepted = post(client, path+'0', {'action': 'accept'})
    chosen_name = accepted['character_proposals'][0]['name']
    assert client.post('/api/'+path+'1', json={'action': 'accept', 'edits': {'name': chosen_name}}).status_code == 409
    assert client.post('/api/'+path+'1', json={'action': 'accept', 'edits': {'name': chosen_name}, 'allow_duplicate': True}).status_code == 409


def test_question_generation_needs_no_typed_question_and_accepts_into_library(client):
    a = character(client)
    item = post(client, 'bridge/requests', {'operation': 'suggest_questions', 'character_ids': [a['id']], 'count': 2})
    raw = response(item, question_proposals=[{'text': 'Would you protect a stranger?', 'rationale': 'Tests the relationship between risk and care.'}, {'text': 'Would you break a promise?'}])
    assert import_many(client, raw)['imported'] == 1
    assert client.get('/api/questions').json == []
    path = f"bridge/requests/{item['id']}/proposals/questions/"
    accepted = post(client, path+'0', {'action': 'accept'})
    qid = accepted['question_proposals'][0]['question_id']
    assert client.get('/api/questions').json[0]['id'] == qid
    run = post(client, 'interrogations', {'character_ids': [a['id']], 'question_id': qid})
    assert run['question_id'] == qid
    post(client, path+'1', {'action': 'reject'})
    assert len(client.get('/api/questions').json) == 1


def test_question_acceptance_reuses_only_normalized_exact_text(client):
    a = character(client)
    q = post(client, 'questions', {'text': 'Would you lie?'})
    item = post(client, 'bridge/requests', {'operation': 'suggest_questions', 'character_ids': [a['id']]})
    import_many(client, response(item, question_proposals=[{'text': 'would you lie?'}]))
    reviewed = post(client, f"bridge/requests/{item['id']}/proposals/questions/0", {'action': 'accept'})
    assert reviewed['question_proposals'][0]['question_id'] == q['id']
    assert reviewed['question_proposals'][0]['reused']


def test_wrong_operation_and_source_lineage_are_rejected_individually(client):
    item = generation(client)
    other = generation(client)
    malformed = response(item, character_proposals=[{'name': 'Invalid meta', 'type': 'meta', 'source_ids': [str(uuid4())]}])
    wrong_operation = {**response(item), 'operation': 'suggest_questions'}
    valid = response(other, character_proposals=[{'name': 'Valid source'}])
    report = import_many(client, malformed, wrong_operation, valid)
    assert report['failed'] == 2 and report['imported'] == 1
    assert client.get('/api/characters').json == []


def test_single_import_document_remains_supported_and_bad_batch_returns_error(client):
    item = generation(client)
    assert post(client, 'bridge/import', response(item, character_proposals=[]))['imported'] == 1
    assert client.post('/api/bridge/import', json={'responses': 'invalid'}).status_code == 400
    assert client.post('/api/bridge/import', json={'schema_version': 99, 'responses': []}).status_code == 400


def test_new_proposals_survive_restart_and_old_records_are_unchanged(client):
    from character_lab import create_app
    a, q, original = setup_run(client)
    post(client, 'bridge/refresh', {'request_id': original['id'], 'response': response_for(a, q, original)})
    repo = client.application.extensions['repository']
    before = {table: repo.read(table) for table in ['characters', 'answers', 'questions', 'interrogations', 'lineage']}
    item = generation(client)
    import_many(client, response(item, character_proposals=[{'name': 'New proposal'}]))
    restarted = create_app({'DATA_DIR': client.application.config['DATA_DIR'], 'STORAGE_BACKEND': 'json', 'BRIDGE_BACKEND': 'local'}).test_client()
    stored = restarted.get('/api/bridge/requests/'+item['id']).json
    assert stored['character_proposals'][0]['status'] == 'proposed'
    for table, previous in before.items():
        assert repo.read(table) == previous
    bytes_before = (repo.directory/'requests.json').read_bytes()
    restarted.get('/api/requests')  # duplicate hints must be computed, not persisted over history
    assert (repo.directory/'requests.json').read_bytes() == bytes_before
