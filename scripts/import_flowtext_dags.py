from __future__ import annotations
from forbantearny.config import resource_path

from pathlib import Path
from datetime import datetime
import json
import os
import shutil
import tempfile
import zipfile


TOKEN = "FLOWTEXT_DAGS"
DOWNLOADS_DIR = Path("C:/Users/Admin/Downloads/")

PROJECT_ROOT = Path(__file__).resolve().parent.parent
DAGS_DIR = resource_path("data", root=PROJECT_ROOT) / "dags"
BACKUP_ROOT = DAGS_DIR / "_import_backups"


def validate_dag_json(raw: bytes, source_name: str) -> tuple[str, dict]:
    try:
        data = json.loads(raw.decode("utf-8"))
    except Exception as exc:
        raise RuntimeError(f"{source_name}: invalid UTF-8 JSON: {exc}") from exc

    if not isinstance(data, dict):
        raise RuntimeError(f"{source_name}: DAG JSON root must be an object")

    required = ("dagId", "name", "nodes", "edges")
    missing = [key for key in required if key not in data]
    if missing:
        raise RuntimeError(
            f"{source_name}: missing required DAG fields: {', '.join(missing)}"
        )

    dag_id = data["dagId"]
    if not isinstance(dag_id, str) or not dag_id.strip():
        raise RuntimeError(f"{source_name}: dagId must be a non-empty string")

    if not isinstance(data["name"], str):
        raise RuntimeError(f"{source_name}: name must be a string")

    if not isinstance(data["nodes"], list):
        raise RuntimeError(f"{source_name}: nodes must be a list")

    if not isinstance(data["edges"], list):
        raise RuntimeError(f"{source_name}: edges must be a list")

    # Keep destination filenames simple and safe.
    safe_id = "".join(ch for ch in dag_id if ch.isalnum() or ch in "-_")
    if safe_id != dag_id:
        raise RuntimeError(
            f"{source_name}: unsafe dagId {dag_id!r}; only letters, numbers, '-' and '_' are allowed"
        )

    return dag_id, data


def collect_package(zip_path: Path) -> dict[str, bytes]:
    dags: dict[str, bytes] = {}

    with zipfile.ZipFile(zip_path, "r") as zf:
        json_members = [
            member
            for member in zf.infolist()
            if not member.is_dir()
            and member.filename.lower().endswith(".json")
            and not Path(member.filename).name.startswith(".")
        ]

        if not json_members:
            raise RuntimeError("package contains no JSON DAG files")

        for member in json_members:
            raw = zf.read(member)
            dag_id, data = validate_dag_json(raw, member.filename)

            if dag_id in dags:
                raise RuntimeError(f"duplicate dagId in package: {dag_id}")

            # Normalize formatting before installation.
            normalized = (
                json.dumps(data, ensure_ascii=False, indent=2) + "\n"
            ).encode("utf-8")
            dags[dag_id] = normalized

    return dags


def install_package(zip_path: Path) -> None:
    dags = collect_package(zip_path)

    DAGS_DIR.mkdir(parents=True, exist_ok=True)
    BACKUP_ROOT.mkdir(parents=True, exist_ok=True)

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    backup_dir = BACKUP_ROOT / f"{stamp}-{zip_path.stem}"

    replaced: dict[Path, Path] = {}
    created: list[Path] = []

    try:
        # Back up every DAG that will be replaced before changing anything.
        for dag_id in sorted(dags):
            destination = DAGS_DIR / f"{dag_id}.json"
            if destination.exists():
                backup_dir.mkdir(parents=True, exist_ok=True)
                backup_path = backup_dir / destination.name
                shutil.copy2(destination, backup_path)
                replaced[destination] = backup_path
            else:
                created.append(destination)

        # Atomic per-file replacement.
        for dag_id, raw in sorted(dags.items()):
            destination = DAGS_DIR / f"{dag_id}.json"

            fd, temp_name = tempfile.mkstemp(
                prefix=f".{dag_id}.",
                suffix=".tmp",
                dir=DAGS_DIR,
            )
            try:
                with os.fdopen(fd, "wb") as f:
                    f.write(raw)
                    f.flush()
                    os.fsync(f.fileno())
                os.replace(temp_name, destination)
            finally:
                if os.path.exists(temp_name):
                    os.unlink(temp_name)

        print(f"Imported {len(dags)} DAG(s) from {zip_path.name}:")
        for dag_id in sorted(dags):
            print(f"  {dag_id}.json")

        if replaced:
            print(f"Backups: {backup_dir}")

    except Exception:
        # Roll back the entire package if any write fails.
        for destination, backup_path in replaced.items():
            if backup_path.exists():
                shutil.copy2(backup_path, destination)

        for destination in created:
            if destination.exists():
                destination.unlink()

        raise

    # Delete only after the complete package installs successfully.
    zip_path.unlink()
    print(f"Deleted package: {zip_path}")
    print()


def main() -> None:
    if not DOWNLOADS_DIR.exists():
        raise SystemExit(f"Downloads folder does not exist: {DOWNLOADS_DIR}")

    if not (PROJECT_ROOT / "pyproject.toml").is_file():
        raise SystemExit(
            "This script should be placed in the FlowText project root "
            "(the folder containing pyproject.toml)."
        )

    matches = sorted(
        (
            path
            for path in DOWNLOADS_DIR.iterdir()
            if path.is_file()
            and path.suffix.lower() == ".zip"
            and TOKEN.lower() in path.name.lower()
        ),
        key=lambda path: (path.stat().st_mtime, path.name.lower()),
    )

    if not matches:
        print(f'No .zip containing "{TOKEN}" found in {DOWNLOADS_DIR}')
        return

    for zip_path in matches:
        print(f"Importing: {zip_path}")
        try:
            install_package(zip_path)
        except Exception as exc:
            print(f"FAILED: {zip_path.name}")
            print(f"Reason: {exc}")
            print("The ZIP was left in Downloads.")
            raise SystemExit(1) from exc

    print("Done.")


if __name__ == "__main__":
    main()
