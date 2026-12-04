"""Runtime paths shared by the application, command-line tools, and notebooks."""

from __future__ import annotations
from forbantearny.config import resource_path

import os
from pathlib import Path

PACKAGE_DIR = Path(__file__).resolve().parent
REPOSITORY_ROOT = PACKAGE_DIR.parents[1]


def _environment_path(name: str, default: Path) -> Path:
    value = os.environ.get(name)
    return Path(value).expanduser().resolve() if value else default.resolve()


PROJECT_ROOT = _environment_path("FLOWTEXT_PROJECT_ROOT", REPOSITORY_ROOT)
DATA_DIR = _environment_path("FLOWTEXT_DATA_DIR", resource_path("data", root=PROJECT_ROOT))
FRONTEND_DIST_DIR = _environment_path("FLOWTEXT_FRONTEND_DIST", PROJECT_ROOT / "apps" / "flowtext" / "frontend" / "dist")
WORKSPACE_DIR = _environment_path("FLOWTEXT_WORKSPACE", resource_path("workspace", root=PROJECT_ROOT))

