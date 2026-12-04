from forbantearny.config import resource_path
from pathlib import Path
import zipfile

TOKEN = "FLOWTEXT_WORKSPACE"
DOWNLOADS_DIR = Path("C:/Users/Admin/Downloads/")

PROJECT_ROOT = Path(__file__).resolve().parent.parent
WORKSPACE_DIR = resource_path("workspace", root=PROJECT_ROOT)


def safe_extract(zip_path: Path, destination: Path) -> None:
    destination = destination.resolve()

    with zipfile.ZipFile(zip_path, "r") as zf:
        for member in zf.infolist():
            target = (destination / member.filename).resolve()

            try:
                target.relative_to(destination)
            except ValueError:
                raise RuntimeError(
                    f"Refusing unsafe path in zip: {member.filename}"
                )

        zf.extractall(destination)


def main() -> None:
    if not DOWNLOADS_DIR.exists():
        raise SystemExit(f"Downloads folder does not exist: {DOWNLOADS_DIR}")

    WORKSPACE_DIR.mkdir(parents=True, exist_ok=True)

    matches = [
        p for p in DOWNLOADS_DIR.iterdir()
        if p.is_file()
        and TOKEN.lower() in p.name.lower()
        and p.suffix.lower() == ".zip"
    ]

    if not matches:
        print(f'No .zip containing "{TOKEN}" found in {DOWNLOADS_DIR}')
        return

    # Import every matching package, oldest first, so the newest package wins
    # if multiple packages happen to be present.
    matches.sort(key=lambda p: p.stat().st_mtime)

    for zip_path in matches:
        print(f"Importing: {zip_path.name}")
        safe_extract(zip_path, WORKSPACE_DIR)
        zip_path.unlink()
        print(f"Imported into: {WORKSPACE_DIR}")
        print(f"Deleted: {zip_path}")

    print("Done.")


if __name__ == "__main__":
    main()
