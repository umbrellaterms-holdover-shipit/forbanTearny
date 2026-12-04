from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

from dotenv import load_dotenv


def _bool_env(name: str, default: bool) -> bool:
    value = os.getenv(name)
    return default if value is None else value.lower() in {"1", "true", "yes", "on"}


@dataclass(frozen=True)
class Config:
    database: str
    openrouter_api_key: str
    openrouter_model: str
    child_count: int
    web_research: bool
    debug: bool
    generation_workers: int

    @classmethod
    def from_env(cls, instance_path: str) -> "Config":
        # Local file configuration is convenient for M0. Real environment
        # variables keep precedence, so deployments can still override it.
        load_dotenv(override=False)
        return cls(
            database=os.getenv("DATABASE_PATH", str(Path(instance_path) / "wander.sqlite3")),
            openrouter_api_key=os.getenv("OPENROUTER_API_KEY", ""),
            openrouter_model=os.getenv("OPENROUTER_MODEL", "openai/gpt-chat-latest"),
            child_count=max(2, min(20, int(os.getenv("CHILD_COUNT", "10")))),
            web_research=_bool_env("WEB_RESEARCH", True),
            debug=_bool_env("FLASK_DEBUG", False),
            generation_workers=max(1, min(4, int(os.getenv("GENERATION_WORKERS", "2")))),
        )

    def as_flask_config(self) -> dict:
        return {
            "DATABASE": self.database,
            "OPENROUTER_API_KEY": self.openrouter_api_key,
            "OPENROUTER_MODEL": self.openrouter_model,
            "CHILD_COUNT": self.child_count,
            "WEB_RESEARCH": self.web_research,
            "DEBUG": self.debug,
            "GENERATION_WORKERS": self.generation_workers,
        }
