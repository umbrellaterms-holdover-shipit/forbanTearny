"""Build emdgaze.exe on Windows using the existing forbanTearny checkout.

Put this file in the forbanTearny project root, beside pyproject.toml.
It does not download dependencies or modify the source program.
"""
from __future__ import annotations

import importlib.util
import os
from pathlib import Path
import shutil
import subprocess
import sys

# Editable build settings
APP_NAME = "emdgaze"
COPY_PERSONAL_CONFIG = False
SHOW_CONSOLE = True  # Keep True until the packaged app is tested.
CLEAN_BUILD = True
MODEL_FILENAME = "face_landmarker.task"

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "scratch" / "gaze" / "emdgaze.py"
STAGING = ROOT / "build" / "emdgaze_entry.py"
OUTPUT = ROOT / "dist" / APP_NAME


def ensure_dependencies() -> None:
    missing = [
        name for name in ("PyInstaller", "pygame", "cv2", "numpy", "yaml", "mediapipe")
        if importlib.util.find_spec(name) is None
    ]
    if missing:
        raise SystemExit(
            "Missing packages in the selected Python environment: "
            + ", ".join(missing)
            + "\nInstall them in your Python 3.12 environment before building."
        )


def locate_model() -> Path:
    # Reuse the project's existing resource resolver, including configuration.
    sys.path.insert(0, str(ROOT / "src"))
    from forbantearny.config import resource_path

    model = resource_path("runtime", root=ROOT) / MODEL_FILENAME
    if not model.is_file() or model.stat().st_size == 0:
        raise SystemExit(
            f"Cannot package emdgaze: missing MediaPipe model:\n{model}\n"
            "Put face_landmarker.task at that configured runtime location, "
            "then rerun the builder. No automatic model downloads are attempted."
        )
    return model


def create_entrypoint() -> None:
    # Preserve the original experiment. The staged copy only supplies EXE paths.
    source_text = SOURCE.read_text(encoding="utf-8")
    marker = "from __future__ import annotations"
    if not source_text.startswith(marker):
        raise SystemExit("Unexpected emdgaze.py header; review before packaging.")

    bootstrap = r"""
import os as _emd_os
import sys as _emd_sys
from pathlib import Path as _emd_Path
if getattr(_emd_sys, "frozen", False):
    _emd_base = _emd_Path(_emd_sys.executable).resolve().parent
    _emd_os.environ["FORBANTEARNY_ROOT"] = str(_emd_base)
    _emd_os.environ["FORBANTEARNY_RUNTIME"] = str(_emd_base / "apex-ignore" / "runtime")
    _emd_os.chdir(_emd_base)
"""
    STAGING.parent.mkdir(parents=True, exist_ok=True)
    STAGING.write_text(
        marker + "\n" + bootstrap + "\n"
        + source_text[len(marker):].lstrip("\r\n"),
        encoding="utf-8",
    )


def main() -> None:
    if sys.platform != "win32" or sys.version_info[:2] != (3, 12) or sys.maxsize <= 2**32:
        raise SystemExit("Build this Windows executable on Windows (Python 3.12).")
    if not (ROOT / "pyproject.toml").is_file() or not SOURCE.is_file():
        raise SystemExit(
            "Place build_emdgaze.py in the forbanTearny project root "
            "(beside pyproject.toml)."
        )
    ensure_dependencies()
    model = locate_model()
    create_entrypoint()

    command = [
        sys.executable, "-m", "PyInstaller",
        "--noconfirm",
        "--onedir",
        "--console" if SHOW_CONSOLE else "--windowed",
        "--name", APP_NAME,
        "--paths", str(ROOT / "src"),
        "--collect-all", "mediapipe",
        "--distpath", str(ROOT / "dist"),
        "--workpath", str(ROOT / "build" / "pyinstaller"),
        "--specpath", str(ROOT / "build"),
    ]
    if CLEAN_BUILD:
        command.append("--clean")
    command.append(str(STAGING))

    print("Packaging:", SOURCE)
    subprocess.run(command, cwd=ROOT, check=True)

    # External assets remain readable/editable next to the executable.
    target_model_dir = OUTPUT / "apex-ignore" / "runtime"
    target_model_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(model, target_model_dir / MODEL_FILENAME)

    config = ROOT / "var" / "EMDRemember.yaml"
    if COPY_PERSONAL_CONFIG and config.is_file():
        target_config = OUTPUT / "var" / config.name
        target_config.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(config, target_config)
    else:
        print("Note: personal YAML not copied; app uses defaults.")

    exe = OUTPUT / (APP_NAME + ".exe")
    if not exe.is_file():
        raise RuntimeError("PyInstaller returned successfully, but EXE is missing.")
    print(f"\nBuild finished: {exe}")
    print("Run python package_emdgaze.py to create the distribution ZIP.")


if __name__ == "__main__":
    main()
