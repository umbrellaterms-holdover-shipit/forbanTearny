import pytest

from dumbmachine_learning.settings import read_openrouter_key


def test_key_file_loading(tmp_path):
    path = tmp_path / "openrouter.key"
    path.write_text("  sk-test\n", encoding="utf-8")
    assert read_openrouter_key(path) == "sk-test"


def test_missing_key_has_actionable_error(tmp_path):
    with pytest.raises(ValueError, match="Create it"):
        read_openrouter_key(tmp_path / "openrouter.key")
