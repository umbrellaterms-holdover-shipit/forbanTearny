import json
from pathlib import Path

import pytest

from character_lab import create_app
from character_lab.names import NameLibrary, name_key
from test_lab import client, post, character, setup_run
from test_exchange_revision import generation, response, import_many


def test_supplied_library_pairs_names_within_locale():
    library = NameLibrary(Path(__file__).resolve().parents[1] / 'assets/datasets/character_name_pools.json')
    assert len(library.groups) == 10
    used = []
    for _ in range(50):
        chosen = library.choose(used)
        group = library.groups[chosen['locale']]
        assert any(chosen['name'] == f'{first} {last}' for first in group['first_names'] for last in group['last_names'])
        assert name_key(chosen['name']) not in {name_key(n) for n in used}
        used.append(chosen['name'])


def test_nearly_exhausted_group_fallback_and_exhaustion(tmp_path):
    path = tmp_path/'names.json'
    path.write_text(json.dumps({'schema_version': 1, 'groups': {'a': {'first_names': ['Ada'], 'last_names': ['One', 'Two']}, 'b': {'first_names': ['Mira'], 'last_names': ['Three']}}}))
    library = NameLibrary(path)
    assert library.choose(['ADA ONE'], 'a') == {'name': 'Ada Two', 'locale': 'a'}
    assert library.choose(['Ada One', 'Ada Two'], 'a') == {'name': 'Mira Three', 'locale': 'b'}
    with pytest.raises(ValueError, match='All names'):
        library.choose(['Ada One', 'Ada Two', 'Mira Three'])
    with pytest.raises(ValueError, match='Unknown name locale'):
        library.choose([], 'unknown')


def test_source_proposals_are_named_after_import_and_reserved_across_batches(client):
    existing = post(client, 'names/random', {})['name']
    character(client, existing)
    first, second = generation(client, count=2), generation(client, count=2)
    assert 'name' not in first['payload']['response_schema']['$defs']['SourceProposal'].get('required', [])
    assert 'omit name' in first['payload']['instructions']
    assert 'name_pools' not in first['payload']
    raw1 = response(first, character_proposals=[{'description': 'Independent behavior.', 'origin': 'Film'}, {'name': existing, 'description': 'Another motivation.'}])
    raw2 = response(second, character_proposals=[{'name': existing}, {'description': 'Another independent personality.'}])
    assert import_many(client, raw1, raw2)['imported'] == 2
    records = [client.get('/api/bridge/requests/'+item['id']).json for item in (first, second)]
    proposals = [p for r in records for p in r['character_proposals']]
    names = [p['name'] for p in proposals]
    assert len(set(names+[existing])) == 5
    assert proposals[0]['description'] == 'Independent behavior.'
    assert proposals[0]['origin'] == 'Film'
    assert records[0]['response']['character_proposals'][1]['name'] == existing  # imported provenance retained
    before = [p.copy() for p in records[0]['character_proposals']]
    assert import_many(client, raw1)['duplicates'] == 1
    assert client.get('/api/bridge/requests/'+first['id']).json['character_proposals'] == before
    candidate = post(client, 'names/random', {})['name']
    assert candidate not in names+[existing]


def test_source_reroll_changes_only_name_persists_and_allows_manual_edit(client):
    item = generation(client)
    import_many(client, response(item, character_proposals=[{'description': 'A coherent description.', 'origin': 'A film'}]))
    before = client.get('/api/bridge/requests/'+item['id']).json
    path = f"bridge/requests/{item['id']}/proposals/characters/0"
    rerolled = post(client, path, {'action': 'reroll_name'})
    old, new = before['character_proposals'][0], rerolled['character_proposals'][0]
    assert new['name'] != old['name']
    assert {k: v for k, v in new.items() if k not in {'name', 'name_locale'}} == {k: v for k, v in old.items() if k not in {'name', 'name_locale'}}
    assert rerolled['response'] == before['response']
    restarted = create_app({'DATA_DIR': client.application.config['DATA_DIR']}).test_client()
    assert restarted.get('/api/bridge/requests/'+item['id']).json['character_proposals'][0]['name'] == new['name']
    accepted = post(client, path, {'action': 'accept', 'edits': {'name': 'Manually Chosen'}})
    stored = client.get('/api/characters/'+accepted['character_proposals'][0]['character_id']).json
    assert stored['name'] == 'Manually Chosen'
    assert stored['description'] == 'A coherent description.'
    assert client.post('/api/'+path, json={'action': 'reroll_name'}).status_code == 400


def test_reflection_names_do_not_rename_sources_or_change_synthesis(client):
    a, q, _ = setup_run(client)
    repo = client.application.extensions['repository']
    original = repo.read('characters')
    item = post(client, 'reflections', {'character_ids': [a['id']], 'question_id': q['id']})
    assert repo.read('characters') == original
    assert 'name' not in item['payload']['response_schema']['$defs']['Proposal'].get('required', [])
    raw = response(item, proposals=[{'source_ids': [a['id']], 'description': 'Stable personality.', 'relationship': 'Care drives caution.', 'principles': 'Preserve the evidence.'}])
    import_many(client, raw)
    rid = client.get('/api/bridge/requests/'+item['id']).json['reflection_id']
    before = client.get('/api/reflections/'+rid).json
    rerolled = post(client, f'reflections/{rid}/proposals/0', {'action': 'reroll_name'})
    assert before['proposals'][0]['name'] != rerolled['proposals'][0]['name']
    for field in ['source_ids', 'description', 'relationship', 'principles']:
        assert rerolled['proposals'][0][field] == before['proposals'][0][field]
    accepted = post(client, f'reflections/{rid}/proposals/0', {'action': 'accept', 'edits': {'name': 'A Manual Name'}})
    meta_id = accepted['proposals'][0]['character_id']
    assert client.get('/api/characters/'+meta_id).json['name'] == 'A Manual Name'
    names_before = {c['id']: c['name'] for c in repo.read('characters')}
    for operation in ['interrogate', 'reflect', 'synthesize', 'compare']:
        post(client, 'bridge/requests', {'operation': operation, 'character_ids': [meta_id], 'question_id': q['id']})
    assert {c['id']: c['name'] for c in repo.read('characters')} == names_before


def test_manual_names_are_unique_case_and_unicode_normalized(client):
    one = character(client, 'Élodie Martin')
    assert client.post('/api/characters', json={'name': 'E\u0301LODIE MARTIN'}).status_code == 409
    two = character(client, 'Other Name')
    assert client.patch('/api/characters/'+two['id'], json={'name': 'élodie martin'}).status_code == 409
    assert client.patch('/api/characters/'+one['id'], json={'description': 'An edit without renaming.'}).status_code == 200
    chosen = post(client, 'names/random', {'locale': 'fr_FR', 'exclude_names': ['Élodie Martin']})
    assert chosen['locale'] == 'fr_FR'
    assert name_key(chosen['name']) != name_key(one['name'])
    assert client.post('/api/names/random', json={'locale': 'nonexistent'}).status_code == 400


def test_manual_creation_without_name_uses_default_library(client):
    one = post(client, 'characters', {'description': 'Personality specified before the name.'})
    two = post(client, 'characters', {'description': 'A separate personality.'})
    assert one['name'] and two['name'] and one['name'] != two['name']
    assert one['description'] == 'Personality specified before the name.'
    assert client.post('/api/characters', json={'name': ''}).status_code == 400


def test_existing_proposals_are_not_renamed_on_read_or_new_reflection(client):
    a, q, _ = setup_run(client)
    repo = client.application.extensions['repository']
    legacy = {'id': 'legacy-reflection', 'created_at': '2026-01-01T00:00:00Z', 'question_id': q['id'], 'source_ids': [a['id']], 'analysis': 'Original.', 'proposals': [{'name': 'Existing proposal', 'status': 'proposed', 'source_ids': [a['id']]}]}
    repo.write('reflections', [legacy])
    client.get('/api/reflections')
    client.get('/api/requests')
    post(client, 'reflections', {'character_ids': [a['id']], 'question_id': q['id']})
    assert repo.read('reflections') == [legacy]
