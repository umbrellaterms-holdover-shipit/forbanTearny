"""Inventory a Python workspace using its .gitignore files, without changing Git."""

import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import tempfile
from datetime import datetime, timezone


# Configuration
START_DIRECTORY = None  # None: script directory, then current working directory
REPORT_FILENAME = "workspace_report.json"
HASH_FILES = True  # Set False for a fast, path-and-size-only inventory


def find_project_root():
    starts = [Path(START_DIRECTORY)] if START_DIRECTORY is not None else [
        Path(__file__).resolve().parent, Path.cwd()
    ]
    for start in starts:
        start = start.expanduser().resolve()
        if not start.is_dir():
            raise RuntimeError(f"Not a directory: {start}")
        for directory in (start, *start.parents):
            if (directory / "pyproject.toml").is_file():
                return directory
    raise RuntimeError("No pyproject.toml found above the starting directory.")


def git_run(args, root, env, data=None, allowed=(0,)):
    result = subprocess.run(
        args, cwd=root, env=env, input=data,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    )
    if result.returncode not in allowed or result.stderr:
        raise RuntimeError(result.stderr.decode("utf-8", "replace").strip()
                           or f"Git exited with code {result.returncode}")
    return result.stdout


def ignored_paths(git, root, env, entries):
    ignored = set()
    for offset in range(0, len(entries), 4096):
        batch = entries[offset:offset + 4096]
        paths = [os.fsencode(relative + ("/" if is_dir else ""))
                 for relative, is_dir, _ in batch]
        data = git_run(git + ["check-ignore", "--no-index", "-z", "--stdin"],
                       root, env, b"\0".join(paths) + b"\0", allowed=(0, 1))
        ignored.update(os.fsdecode(p).removesuffix("/")
                       for p in data.split(b"\0") if p)
    return ignored


def file_record(path, relative):
    before = path.stat(follow_symlinks=False)
    if not stat.S_ISREG(before.st_mode):
        raise OSError("Not a regular file")
    digest = None
    if HASH_FILES:
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        after = path.stat(follow_symlinks=False)
        if (before.st_size, before.st_mtime_ns, before.st_ino) != (
            after.st_size, after.st_mtime_ns, after.st_ino
        ):
            raise OSError("File changed while hashing; rerun when workspace is idle")
    return {"path": relative, "size_bytes": before.st_size,
            "modified_ns": before.st_mtime_ns, "sha256": digest}


def inventory(root, git, env):
    files, rules, skipped, errors = [], [], [], []
    pending = [root]
    ignored_count = 0
    while pending:
        entries = []
        for directory in pending:
            try:
                with os.scandir(directory) as children:
                    for entry in children:
                        path = Path(entry.path)
                        relative = path.relative_to(root).as_posix()
                        if entry.name.casefold() == ".git" or relative == REPORT_FILENAME:
                            continue
                        try:
                            # Do not follow links or Windows junctions out of the workspace.
                            linked = entry.is_symlink() or path.is_junction()
                            is_dir = not linked and entry.is_dir(follow_symlinks=False)
                            entries.append((relative, is_dir, linked))
                            # Record even a self-ignored rule file in an included directory.
                            if entry.name == ".gitignore" and not linked and entry.is_file(follow_symlinks=False):
                                raw = path.read_bytes()
                                rule = {"path": relative, "sha256": hashlib.sha256(raw).hexdigest()}
                                try:
                                    rule["content"] = raw.decode("utf-8")
                                except UnicodeDecodeError:
                                    rule["content_base64"] = base64.b64encode(raw).decode("ascii")
                                rules.append(rule)
                        except OSError as exc:
                            errors.append({"path": relative, "error": str(exc)})
            except OSError as exc:
                errors.append({"path": directory.relative_to(root).as_posix(), "error": str(exc)})
        ignored = ignored_paths(git, root, env, entries)
        pending = []
        for relative, is_dir, linked in entries:
            path = root / relative
            if relative in ignored:
                ignored_count += 1
            elif linked:
                skipped.append({"path": relative, "reason": "symlink or junction"})
            elif is_dir:
                pending.append(path)
            else:
                try:
                    files.append(file_record(path, relative))
                except OSError as exc:
                    errors.append({"path": relative, "error": str(exc)})
        print(f"Scanned {len(files):,} files; {len(pending):,} directories remaining at next level", flush=True)
    return {
        "schema_version": 1,
        "generated_utc": datetime.now(timezone.utc).isoformat(),
        "project_directory_name": root.name,
        "ignore_policy": "Root and nested .gitignore only, regardless of Git tracking status. No global or .git/info/exclude rules.",
        "always_excluded": [".git metadata at every depth", REPORT_FILENAME],
        "hash_algorithm": "sha256" if HASH_FILES else None,
        "complete": not errors and not skipped,
        "file_count": len(files),
        "total_bytes": sum(f["size_bytes"] for f in files),
        "ignored_entries": ignored_count,
        "gitignore_files": sorted(rules, key=lambda r: r["path"]),
        "files": sorted(files, key=lambda f: f["path"]),
        "skipped": sorted(skipped, key=lambda s: s["path"]),
        "errors": errors,
    }


def main():
    root = find_project_root()
    executable = shutil.which("git")
    if not executable:
        raise RuntimeError("Git is required. Install Git for Windows or add it to PATH.")
    if Path(REPORT_FILENAME).name != REPORT_FILENAME:
        raise RuntimeError("REPORT_FILENAME must be a filename, not a path.")
    print(f"Project root: {root}")
    if not (root / ".gitignore").is_file():
        print("WARNING: No root .gitignore found. Nested rules still apply.")

    # An isolated, temporary Git directory makes this independent of the actual
    # repository/index, global ignore rules, and even the presence of .git.
    env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
    with tempfile.TemporaryDirectory(prefix="workspace-inventory-") as temporary:
        empty_config = Path(temporary) / "empty"
        empty_config.touch()
        env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=str(empty_config))
        metadata = Path(temporary) / "git"
        git_run([executable, "init", "--bare", "--quiet", "--template=", str(metadata)], root, env)
        git = [executable, f"--git-dir={metadata}", f"--work-tree={root}",
               "-c", f"core.excludesFile={empty_config}"]
        report = inventory(root, git, env)

    output = root / REPORT_FILENAME
    # Replace only this utility's report, never a source file.
    if output.is_symlink() or output.is_junction():
        raise RuntimeError(f"Refusing to overwrite linked report path: {output}")
    if output.exists():
        try:
            previous = json.loads(output.read_text(encoding="utf-8"))
            if not isinstance(previous, dict) or previous.get("schema_version") != 1 or "gitignore_files" not in previous or "files" not in previous:
                raise ValueError("unrecognized report")
        except (OSError, ValueError) as exc:
            raise RuntimeError(f"Refusing to overwrite existing non-report file: {output}") from exc
    temporary_output = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=root,
                                         prefix=".inventory-", suffix=".tmp", delete=False) as stream:
            temporary_output = Path(stream.name)
            json.dump(report, stream, indent=2, ensure_ascii=True)
            stream.write("\n")
        os.replace(temporary_output, output)
    finally:
        if temporary_output is not None:
            temporary_output.unlink(missing_ok=True)
    print(f"\nReport: {output}")
    print(f"Files: {report['file_count']:,}; bytes: {report['total_bytes']:,}")
    print(f"Ignore files: {len(report['gitignore_files'])}; ignored entries: {report['ignored_entries']:,}")
    if not report["complete"]:
        print("WARNING: Some entries could not be inventoried. See skipped/errors.")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
