from wander.config import Config


def test_env_file_is_loaded_without_overriding_environment(monkeypatch, tmp_path):
    monkeypatch.chdir(tmp_path)
    (tmp_path / ".env").write_text(
        "OPENROUTER_API_KEY=from-file\nOPENROUTER_MODEL=openai/gpt-chat-latest\n",
        encoding="utf-8",
    )
    monkeypatch.setenv("OPENROUTER_API_KEY", "from-environment")
    config = Config.from_env(str(tmp_path / "instance"))
    assert config.openrouter_api_key == "from-environment"
    assert config.openrouter_model == "openai/gpt-chat-latest"
