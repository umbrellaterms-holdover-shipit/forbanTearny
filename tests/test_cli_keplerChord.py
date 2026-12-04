from datetime import datetime

import pytest

from planetary_harmony import cli, settings

CONFIGURED_YEARS = 3
CONFIGURED_DURATION = 12
CONFIGURED_START = datetime.fromisoformat("2000-01-01T00:00:00+00:00")
OVERRIDE_YEARS = 2
OVERRIDE_DURATION = 1
OVERRIDE_START_YEAR = 2026
SUCCESS_EXIT_CODE = 0
ARGUMENT_ERROR_EXIT_CODE = 2
LATEST_CAPTURE_INDEX = -1
SOUNDFONT_CAPTURE_INDEX = 0
EXPECTED_INSTRUMENT_COUNT = 128


def test_settings_defaults_and_cli_overrides(monkeypatch):
    captured = []
    monkeypatch.delenv("SOUNDFONT", raising=False)
    monkeypatch.setattr(settings, "SOUNDFONT", "configured.sf2")
    monkeypatch.setattr(settings, "OUTPUT", "configured.wav")
    monkeypatch.setattr(settings, "YEARS", CONFIGURED_YEARS)
    monkeypatch.setattr(settings, "DURATION", CONFIGURED_DURATION)
    monkeypatch.setattr(settings, "START", CONFIGURED_START)
    monkeypatch.setattr(settings, "PRESET", "pentatonic")
    monkeypatch.setattr(cli, "render", lambda sf, out, cfg: captured.append((sf, out, cfg)) or out)
    assert cli.main([]) == SUCCESS_EXIT_CODE
    sf, output, config = captured[LATEST_CAPTURE_INDEX]
    assert (sf, output, config.years, config.duration, config.start) == (
        "configured.sf2", "configured.wav", CONFIGURED_YEARS, CONFIGURED_DURATION, settings.START)
    assert config.preset == "pentatonic"
    assert cli.main(["--years", "2", "--duration", "1", "--soundfont", "override.sf2",
                     "--output", "override.wav", "--start", "2026-10-21T12:00:00Z",
                     "--preset", "major"]) == SUCCESS_EXIT_CODE
    sf, output, config = captured[LATEST_CAPTURE_INDEX]
    assert (sf, output, config.years, config.duration, config.start.year) == (
        "override.sf2", "override.wav", OVERRIDE_YEARS, OVERRIDE_DURATION, OVERRIDE_START_YEAR)
    assert config.preset == "major"
    monkeypatch.setenv("SOUNDFONT", "environment.sf2")
    cli.main([])
    assert captured[LATEST_CAPTURE_INDEX][SOUNDFONT_CAPTURE_INDEX] == "environment.sf2"


@pytest.mark.parametrize("args", [["--duration", "0"], ["--duration", "nan"],
    ["--years", "inf"], ["--start", "2026-10-21"], ["--start", "2026-10-21T12:00:00+01:00"]])
def test_invalid_arguments(args):
    with pytest.raises(SystemExit) as result:
        cli.main(["--soundfont", "unused.sf2", *args])
    assert result.value.code == ARGUMENT_ERROR_EXIT_CODE


def test_list_instruments_needs_no_soundfont_or_synth(monkeypatch, capsys):
    # Deliberately remove the SoundFont and make rendering fail if called.
    monkeypatch.delenv("SOUNDFONT", raising=False)
    monkeypatch.setattr(settings, "SOUNDFONT", None)
    def unexpected_render(*args):
        pytest.fail("Listing instruments must not render audio")
    monkeypatch.setattr(cli, "render", unexpected_render)
    assert cli.main(["--list-instruments"]) == SUCCESS_EXIT_CODE
    lines = capsys.readouterr().out.splitlines()
    assert len(lines) == EXPECTED_INSTRUMENT_COUNT
    assert "9\tGlockenspiel" in lines


def test_unknown_preset_is_a_cli_error():
    with pytest.raises(SystemExit) as result:
        cli.main(["--preset", "missing"])
    assert result.value.code == ARGUMENT_ERROR_EXIT_CODE
