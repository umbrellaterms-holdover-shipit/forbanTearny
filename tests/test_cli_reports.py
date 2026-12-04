from dumbmachine_learning.cli import run


def test_every_command_streams_a_report(tmp_path, monkeypatch, capsys):
    monkeypatch.chdir(tmp_path)
    assert run(["--db", str(tmp_path / "report.db"), "status"]) == 0
    reports = list((tmp_path / "data" / "reports").glob("*-status.txt"))
    assert len(reports) == 1
    text = reports[0].read_text(encoding="utf-8")
    assert "REPORT " in text
    assert "CORPUS" in text
    assert "ORACLE" in text
    assert "CORPUS" in capsys.readouterr().out
