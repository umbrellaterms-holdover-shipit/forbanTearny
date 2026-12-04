import pytest
from bell_lab.config import load_bank, parse_bank


def test_defaults_overrides_explicit(tmp_path):
    path = tmp_path / 'bank.yaml'
    path.write_text('defaults: {decay: 2, brightness: 0.2}\nbells:\n  - {name: a, pitch: 220, brightness: 0.9}\n  - name: b\n    modes:\n      - {frequency: 913, amplitude: 0.5, decay: 1.2}\n')
    a, b = load_bank(path)
    assert a.decay == 2 and a.brightness == .9
    assert b.modes[0].frequency == 913 and b.brightness == .2


@pytest.mark.parametrize('entry, message', [
    ({'name': 'a'}, 'pitch'),
    ({'name': 'a', 'pitch': -1}, 'pitch'),
    ({'name': 'a', 'pitch': 440, 'brightness': 2}, 'brightness'),
    ({'name': '../escape', 'pitch': 440}, 'name'),
    ({'name': 'CON', 'pitch': 440}, 'reserved'),
    ({'name': 'a', 'modes': []}, 'modes'),
    ({'name': 'a', 'modes': [{'frequency': 0, 'amplitude': 1, 'decay': 1}]}, 'frequency'),
])
def test_invalid(entry, message):
    with pytest.raises(ValueError, match=message):
        parse_bank({'bells': [entry]})


def test_duplicate():
    with pytest.raises(ValueError, match='duplicate'):
        parse_bank({'bells': [{'name': n, 'pitch': 440} for n in ['Bell', 'bell']]})


def test_filename_diagnostic(tmp_path):
    path = tmp_path / 'bad.yaml'
    path.write_text('bells: [')
    with pytest.raises(ValueError, match='bad.yaml'):
        load_bank(path)
