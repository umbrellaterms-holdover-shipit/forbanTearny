"""One-time migration from label-based to stable saved-DAG interfaces."""
from __future__ import annotations

import argparse
import copy
import json
import os
import shutil
import tempfile
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any

from flowtext.dags.interfaces import INTERFACE_NAME_RE
from flowtext.storage import DAGS_DIR


@dataclass
class MigrationPlan:
    changed: dict[Path, dict[str, Any]] = field(default_factory=dict)
    skipped: list[Path] = field(default_factory=list)
    conflicts: list[str] = field(default_factory=list)


def _load_graph(path: Path, plan: MigrationPlan) -> dict[str, Any] | None:
    try:
        graph = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        plan.conflicts.append(f"{path.name}: cannot read JSON: {exc}")
        return None
    if not isinstance(graph, dict) or not isinstance(graph.get("nodes"), list) or not isinstance(graph.get("edges"), list):
        plan.conflicts.append(f"{path.name}: graph must contain nodes and edges arrays")
        return None
    dag_id = graph.get("dagId") or path.stem
    if not isinstance(dag_id, str) or not dag_id:
        plan.conflicts.append(f"{path.name}: missing DAG ID")
        return None
    return graph


def _boundary(graph: dict[str, Any], path: Path, plan: MigrationPlan) -> dict[str, list[tuple[str, str]]]:
    result: dict[str, list[tuple[str, str]]] = {"input": [], "output": []}
    for kind in result:
        names: set[str] = set()
        labels: set[str] = set()
        for node in graph["nodes"]:
            if not isinstance(node, dict) or node.get("type") != kind:
                continue
            node_id = node.get("id")
            data = node.get("data")
            if not isinstance(node_id, str) or not INTERFACE_NAME_RE.fullmatch(node_id):
                plan.conflicts.append(f"{path.name}: {kind} node has malformed ID {node_id!r}")
                continue
            if not isinstance(data, dict):
                plan.conflicts.append(f"{path.name}: {kind} node {node_id!r} has malformed data")
                continue
            current = data.get("interface", node_id)
            if not isinstance(current, str) or not INTERFACE_NAME_RE.fullmatch(current):
                plan.conflicts.append(f"{path.name}: {kind} node {node_id!r} has malformed public interface ID {current!r}")
                continue
            label = data.get("label")
            if not isinstance(label, str) or not label:
                plan.conflicts.append(f"{path.name}: {kind} node {node_id!r} has a missing display label")
                continue
            if current in names:
                plan.conflicts.append(f"{path.name}: duplicate public {kind} interface ID {current!r}")
            if label in labels:
                plan.conflicts.append(f"{path.name}: duplicate legacy {kind} label {label!r}; parent edges are ambiguous")
            names.add(current)
            labels.add(label)
            result[kind].append((label, current))
    return result


def _port_id(node_id: str, direction: str, name: str) -> str:
    import re
    slug = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-") or "value"
    return f"{node_id}-{direction}-{slug}"


def plan_migration(dags_dir: Path) -> MigrationPlan:
    plan = MigrationPlan()
    originals: dict[Path, dict[str, Any]] = {}
    by_id: dict[str, tuple[Path, dict[str, Any]]] = {}
    interfaces: dict[str, dict[str, list[tuple[str, str]]]] = {}

    for path in sorted(Path(dags_dir).glob("*.json")):
        graph = _load_graph(path, plan)
        if graph is None:
            continue
        dag_id = str(graph.get("dagId") or path.stem)
        if dag_id in by_id:
            plan.conflicts.append(f"{path.name}: duplicate DAG ID {dag_id!r}")
            continue
        originals[path] = graph
        by_id[dag_id] = (path, graph)
        interfaces[dag_id] = _boundary(graph, path, plan)

    if plan.conflicts:
        return plan

    for path, original in originals.items():
        graph = copy.deepcopy(original)
        for node in graph["nodes"]:
            if isinstance(node, dict) and node.get("type") in {"input", "output"}:
                node["data"]["interface"] = node["data"].get("interface", node["id"])

        for node in graph["nodes"]:
            if not isinstance(node, dict) or node.get("type") != "dag":
                continue
            data = node.get("data", {})
            child_id = str(data.get("dagId") or "")
            if child_id not in interfaces:
                plan.conflicts.append(f"{path.name}: DAG node {node.get('id')!r} references missing DAG {child_id!r}")
                continue
            child = interfaces[child_id]
            for side, kind, direction in (("inputs", "input", "in"), ("outputs", "output", "out")):
                old_to_new = dict(child[kind])
                new_names = {new for _, new in child[kind]}
                existing = data.get(side, [])
                if not isinstance(existing, list):
                    plan.conflicts.append(f"{path.name}: DAG node {node.get('id')!r} has malformed {side}")
                    continue
                existing_by_name = {p.get("name"): p for p in existing if isinstance(p, dict)}
                rebuilt = []
                for old, new in child[kind]:
                    previous = existing_by_name.get(old) or existing_by_name.get(new) or {}
                    rebuilt.append({**previous, "id": previous.get("id") or _port_id(str(node.get("id")), direction, new), "name": new})
                data[side] = rebuilt
                for edge in graph["edges"]:
                    if not isinstance(edge, dict):
                        continue
                    edge_matches = edge.get("target") == node.get("id") if kind == "input" else edge.get("source") == node.get("id")
                    if not edge_matches:
                        continue
                    handle_key = "targetHandle" if kind == "input" else "sourceHandle"
                    handle = edge.get(handle_key)
                    if handle in old_to_new:
                        edge[handle_key] = old_to_new[handle]
                    elif handle not in new_names:
                        plan.conflicts.append(
                            f"{path.name}: edge {edge.get('id')!r} uses unknown {kind} port {handle!r} on DAG node {node.get('id')!r}"
                        )

        if graph != original:
            plan.changed[path] = graph
        else:
            plan.skipped.append(path)

    return plan


def _atomic_write(path: Path, graph: dict[str, Any]) -> None:
    fd, temp_name = tempfile.mkstemp(prefix=f".{path.stem}.", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as stream:
            json.dump(graph, stream, ensure_ascii=False, indent=2)
            stream.write("\n")
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp_name, path)
    finally:
        if os.path.exists(temp_name):
            os.unlink(temp_name)


def apply_migration(plan: MigrationPlan, backup_root: Path, *, allow_conflicts: bool = False) -> Path | None:
    if plan.conflicts and not allow_conflicts:
        raise RuntimeError("migration has conflicts; no files were changed")
    if not plan.changed:
        return None
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    backup_dir = Path(backup_root) / stamp
    backup_dir.mkdir(parents=True, exist_ok=False)
    for path in plan.changed:
        shutil.copy2(path, backup_dir / path.name)
    try:
        for path, graph in plan.changed.items():
            _atomic_write(path, graph)
    except Exception:
        for path in plan.changed:
            shutil.copy2(backup_dir / path.name, path)
        raise
    return backup_dir


def print_report(plan: MigrationPlan, *, dry_run: bool, backup_dir: Path | None = None) -> None:
    prefix = "WOULD CHANGE" if dry_run else "CHANGED"
    for path in plan.changed:
        print(f"{prefix}: {path.name}")
    for path in plan.skipped:
        print(f"SKIPPED (already current): {path.name}")
    for conflict in plan.conflicts:
        print(f"CONFLICT: {conflict}")
    print(f"Summary: {len(plan.changed)} changed, {len(plan.skipped)} skipped, {len(plan.conflicts)} conflicts")
    if backup_dir:
        print(f"Backups: {backup_dir}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Migrate saved DAGs to stable public interface IDs")
    parser.add_argument("--dags-dir", type=Path, default=DAGS_DIR)
    parser.add_argument("--backup-dir", type=Path, help="backup root (default: <dags-dir>/_interface_migration_backups)")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--allow-conflicts", action="store_true", help="apply unambiguous changes while preserving and reporting conflicting references")
    args = parser.parse_args(argv)
    plan = plan_migration(args.dags_dir)
    if plan.conflicts and not args.allow_conflicts:
        print_report(plan, dry_run=args.dry_run)
        return 1
    backup_dir = None if args.dry_run else apply_migration(plan, args.backup_dir or args.dags_dir / "_interface_migration_backups", allow_conflicts=args.allow_conflicts)
    print_report(plan, dry_run=args.dry_run, backup_dir=backup_dir)
    return 1 if plan.conflicts else 0


if __name__ == "__main__":
    raise SystemExit(main())
