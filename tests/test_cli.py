import pytest
from bell_lab.cli import main


@pytest.mark.parametrize('command', ['render', 'preview'])
@pytest.mark.parametrize('seconds', [None, '2.5'])
def test_fade_option_forwarded(command, seconds, monkeypatch, tmp_path):
    calls = []
    monkeypatch.setattr('bell_lab.cli.synthesize', lambda bell, **kwargs: calls.append(kwargs))
    monkeypatch.setattr('bell_lab.cli.preview', lambda audio: None)
    monkeypatch.setattr('bell_lab.cli.export_wav', lambda *args: None)
    args = [command, 'banks/bronze.yaml']
    args += ['cathedral'] if command == 'preview' else ['--output', str(tmp_path)]
    if seconds is not None:
        args += ['--fade-seconds', seconds]
    main(args)
    assert calls and all(c['fade_seconds'] == (float(seconds) if seconds else 1) for c in calls)


def test_preview_only_selected_bell(monkeypatch):
    played = []
    monkeypatch.setattr('bell_lab.cli.preview', lambda audio: played.append(audio))
    main(['preview', 'banks/bronze.yaml', 'cathedral', '--max-duration', '.05'])
    assert len(played) == 1 and len(played[0]) == 2205


def test_missing_bell(capsys):
    with pytest.raises(SystemExit) as exc:
        main(['preview', 'banks/bronze.yaml', 'unknown'])
    assert exc.value.code == 2
    assert 'unknown' in capsys.readouterr().err


def test_invalid_recipe_parameter(tmp_path, capsys):
    recipe = tmp_path/'recipe.yaml'
    recipe.write_text('generator: {count: 1, seed: 42, parameters: {pitch: {distribution: uniform}}}')
    with pytest.raises(SystemExit) as exc:
        main(['generate', str(recipe), '--output', str(tmp_path/'bank.yaml')])
    assert exc.value.code == 2
    assert 'pitch' in capsys.readouterr().err
