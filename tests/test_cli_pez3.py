import json
from meaning_interrogator import cli
from meaning_interrogator.llm import load_settings, OpenRouterClient

def test_interactive_loop(monkeypatch, capsys, tmp_path):
    class Client:
        attempts = 1
        def complete(self, instructions, payload):
            if "text" in payload:
                return json.dumps({"concepts": ["A", "B"] if payload["defining_concept"] is None else [], "definition_provided": False})
            if "question" not in payload:
                return json.dumps({"question": "Are any A not B?"})
            op = "ALL" if payload["answer"] == "Every A is B" else "SOME_NOT"
            return json.dumps({"concepts": ["A", "B"], "assertions": [{"operator": op, "left": "A", "right": "B"}], "unrepresentable": [], "notes": []})
    answers = iter(["Every A is B", "/state", "Yes", "/assertions", "/retract 2", "/quit"])
    monkeypatch.setattr(cli, "OpenRouterClient", lambda *args: Client())
    monkeypatch.setattr("builtins.input", lambda prompt: next(answers))
    settings_path = cli.Path.cwd() / "settings.py"
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr("sys.argv", ["meaning-interrogator", "--settings", str(settings_path)])
    assert cli.main() == 0
    output = capsys.readouterr().out
    assert "CONTRADICTION" in output
    assert "From [initial]: Every A is B" in output
    assert "From [answer-1]: Yes" in output
    assert "Session ended." in output
    assert 'What do you mean by "a"?' in output
    assert "formalized subset only" in output
    logs = list((tmp_path / "data").glob("console-*.log"))
    assert len(logs) == 1
    transcript = logs[0].read_text(encoding="utf-8")
    assert "CONTRADICTION" in transcript
    assert "> Every A is B\n" in transcript
    assert "> /retract 2\n" in transcript
    assert "> /quit\n" in transcript
    assert "Session ended." in transcript

def test_help_logs_and_restores_streams(monkeypatch, tmp_path, capsys):
    import sys
    import pytest
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr("sys.argv", ["meaning-interrogator", "--help"])
    stdout, stderr = sys.stdout, sys.stderr
    for _ in range(2):
        with pytest.raises(SystemExit) as exc:
            cli.main()
        assert exc.value.code == 0
        assert sys.stdout is stdout
        assert sys.stderr is stderr
    logs = list((tmp_path / "data").glob("*.log"))
    assert len(logs) == 2
    assert all("--question-limit" in path.read_text(encoding="utf-8") for path in logs)

def test_settings_and_key_file(tmp_path, monkeypatch):
    path = tmp_path / "settings.py"
    path.write_text('OPENROUTER_MODEL="deepseek/deepseek-v3.2"\nOPENROUTER_BASE_URL="https://openrouter.ai/api/v1"\nOPENROUTER_KEY_FILE="openrouter.key"\nLLM_ATTEMPTS=3\nLLM_TIMEOUT_SECONDS=60\n')
    (tmp_path / "openrouter.key").write_text("fake-key-for-test")
    for name in ("OPENROUTER_API_KEY", "OPENROUTER_MODEL", "OPENROUTER_BASE_URL"):
        monkeypatch.delenv(name, raising=False)
    settings, directory = load_settings(path)
    client = OpenRouterClient(settings, directory)
    assert client.model == "deepseek/deepseek-v3.2"
    assert client.client.api_key == "fake-key-for-test"
    monkeypatch.setenv("OPENROUTER_API_KEY", "environment-test-key")
    monkeypatch.setenv("OPENROUTER_MODEL", "another/model")
    overridden = OpenRouterClient(settings, directory)
    assert overridden.model == "another/model"
    assert overridden.client.api_key == "environment-test-key"
