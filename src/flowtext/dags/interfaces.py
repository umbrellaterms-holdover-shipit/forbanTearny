"""Stable public interface names for saved FlowText DAGs."""
from __future__ import annotations

import re
from typing import Any


INTERFACE_NAME_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_-]*")


class DAGInterfaceError(ValueError):
    pass


def interface_name(node: dict[str, Any]) -> str:
    """Return a boundary node's explicit public name; legacy labels are invalid."""
    kind = node.get("type")
    if kind not in {"input", "output"}:
        raise DAGInterfaceError(f"node {node.get('id')!r} is not an input or output")
    value = node.get("data", {}).get("interface")
    if not isinstance(value, str) or not INTERFACE_NAME_RE.fullmatch(value):
        raise DAGInterfaceError(
            f"{kind} node {node.get('id')!r} has invalid or missing public interface ID"
        )
    return value


def graph_interface(graph: dict[str, Any]) -> dict[str, list[str]]:
    result = {"inputs": [], "outputs": []}
    for kind, key in (("input", "inputs"), ("output", "outputs")):
        for node in graph.get("nodes", []):
            if isinstance(node, dict) and node.get("type") == kind:
                result[key].append(interface_name(node))
        duplicates = sorted({name for name in result[key] if result[key].count(name) > 1})
        if duplicates:
            raise DAGInterfaceError(
                f"duplicate public {kind} interface ID(s): {', '.join(duplicates)}"
            )
    return result

