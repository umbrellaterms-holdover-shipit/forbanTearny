from forbantearny.config import resource_path
from pathlib import Path

ROOT = resource_path("workspace")

FILES = {
    "objective.md": """# Objective

Make Evelyn care about a new fictional character through low-stakes fiction experiments.

""",
    "player/notes.md": """# Player Notes

No experiments have been run yet.

""",
    "observations/latest.md": """# Latest Observation

No observation yet.

""",
    "player/next-action.md": "",
}

for relative_path, content in FILES.items():
    path = ROOT / relative_path
    path.parent.mkdir(parents=True, exist_ok=True)

    if path.exists():
        print(f"SKIP   {path} (already exists)")
        continue

    path.write_text(content, encoding="utf-8")
    print(f"CREATE {path}")

print(f"\nWorkspace ready at: {ROOT.resolve()}")
