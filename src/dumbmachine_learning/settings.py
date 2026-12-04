"""Project configuration.

Keep the OpenRouter credential in ``openrouter.key`` at the repository root. The
file should contain only the key (surrounding whitespace is ignored).
"""
from forbantearny.config import resource_path

from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[2]
DATABASE_PATH = resource_path("data", root=PROJECT_ROOT) / "dumbmachine.db"
OPENROUTER_KEY_PATH = PROJECT_ROOT / "openrouter.key"
OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
ORACLE_MODEL = "deepseek/deepseek-v3.2"
ORACLE_TIMEOUT_SECONDS = 60.0


def read_openrouter_key(path: Path = OPENROUTER_KEY_PATH) -> str:
    try:
        key = path.read_text(encoding="utf-8").strip()
    except FileNotFoundError as error:
        raise ValueError(
            f"OpenRouter key file not found: {path}. Create it with only your API key."
        ) from error
    if not key:
        raise ValueError(f"OpenRouter key file is empty: {path}")
    return key

