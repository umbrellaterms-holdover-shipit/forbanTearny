"""A small deterministic textual DSL for constructing and patching FlowText DAGs.

The compiler deliberately targets FlowText's existing JSON graph representation.
It does not execute graphs or infer missing ports.
"""
from __future__ import annotations

import argparse
import copy
import json
import re
import sys
from dataclasses import dataclass
from html import escape
from pathlib import Path
from typing import Any

from flowtext.dags.interfaces import DAGInterfaceError, graph_interface
from flowtext.storage import DAGS_DIR, REGISTRY_FILE, read_json


class FlowTextDSLError(ValueError):
    """A source error with a stable, user-facing message."""


@dataclass(frozen=True)
class Endpoint:
    node: str
    port: str | None = None


@dataclass
class Template:
    name: str
    params: list[str]
    body: list[tuple[int, str]]


_NAME = r"[A-Za-z_][A-Za-z0-9_-]*"
_REF = re.compile(
    rf'^({_NAME})(?:\.(?:({_NAME})|"((?:[^"\\]|\\.)*)")|\["((?:[^"\\]|\\.)*)"\])?$'
)


def _source_lines(source: str) -> list[tuple[int, str]]:
    """Split statements while respecting quoted strings and template braces."""
    source = source.replace("\r\n", "\n").replace("\r", "\n")
    result: list[tuple[int, str]] = []
    buf = ""
    line_no = 1
    start = 1
    quote = False
    escaped = False
    for ch in source:
        if ch == "\n":
            if quote:
                # JSON strings cannot contain a literal line break. Encode the
                # physical newline here so the statement remains one logical
                # line, then let json.loads decode it back to "\n" later.
                buf += r"\n"
            else:
                text = buf.strip()
                if text:
                    result.append((start, text))
                buf = ""
                start = line_no + 1
            line_no += 1
            escaped = False
            continue
        if not quote and ch == "#":
            # Comments run to the physical end of line.
            while ch != "\n":
                # This branch is replaced below by the index-based cleanup.
                break
        if ch == '"' and not escaped:
            quote = not quote
        if ch == ";" and not quote:
            text = buf.strip()
            if text:
                result.append((start, text))
            buf = ""
            start = line_no
            continue
        buf += ch
        escaped = (ch == "\\" and not escaped) if quote else False
    if quote:
        raise FlowTextDSLError(f"line {start}: unterminated string")
    if buf.strip():
        result.append((start, buf.strip()))
    # Remove comments in a second, quote-aware pass.
    cleaned = []
    for number, text in result:
        q = esc = False
        cut = len(text)
        for i, ch in enumerate(text):
            if ch == '"' and not esc:
                q = not q
            elif ch == "#" and not q:
                cut = i
                break
            esc = (ch == "\\" and not esc) if q else False
        if text[:cut].strip():
            cleaned.append((number, text[:cut].strip()))
    return cleaned


def _json_value(text: str, line: int) -> Any:
    try:
        return json.loads(text)
    except json.JSONDecodeError as exc:
        raise FlowTextDSLError(f"line {line}: expected a JSON value: {exc.msg}") from None


def _port_id(node_id: str, direction: str, name: str) -> str:
    slug = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-") or "value"
    return f"{node_id}-{direction}-{slug}"


def _node(node_id: str, kind: str, label: str, x: int, y: int, **values: Any) -> dict[str, Any]:
    data = {
        "label": label,
        "endpoint": "",
        "dagId": "",
        "field": "value",
        "value": "",
        "persist": False,
        "inputs": [],
        "outputs": [],
    }
    data.update(values)
    return {"id": node_id, "type": kind, "position": {"x": x, "y": y}, "data": data}


class Compiler:
    def __init__(self, dags_dir: Path = DAGS_DIR, base_graph: dict[str, Any] | None = None, registry_file: Path = REGISTRY_FILE):
        self.dags_dir = Path(dags_dir)
        self.registry_file = Path(registry_file)
        self.graph = copy.deepcopy(base_graph) if base_graph is not None else {"nodes": [], "edges": []}
        self.graph.setdefault("nodes", [])
        self.graph.setdefault("edges", [])
        self.aliases: dict[str, str] = {}
        self.templates: dict[str, Template] = {}
        self.exports: dict[str, Endpoint] = {}
        self.parameters: dict[str, Endpoint] = {}
        self.prefix = ""
        self._reindex()

    def _reindex(self) -> None:
        self.aliases.clear()
        for node in self.graph["nodes"]:
            node_id = str(node.get("id", ""))
            if node_id:
                self.aliases[node_id] = node_id

    def _fail(self, line: int, message: str) -> None:
        raise FlowTextDSLError(f"line {line}: {message}")

    def _load(self, dag_id: str, line: int) -> dict[str, Any]:
        if not re.fullmatch(r"[A-Za-z0-9_-]+", dag_id):
            self._fail(line, f"invalid DAG ID {dag_id!r}")
        path = self.dags_dir / f"{dag_id}.json"
        graph = read_json(path, None)
        if not isinstance(graph, dict) or not isinstance(graph.get("nodes"), list) or not isinstance(graph.get("edges"), list):
            self._fail(line, f"referenced DAG @{dag_id} does not exist or is malformed")
        return graph

    def _resolve_transform(self, requested: str, line: int) -> dict[str, Any]:
        registry = read_json(self.registry_file, None)
        if not isinstance(registry, list):
            self._fail(line, f"transform registry is missing or malformed: {self.registry_file}")
        entries = [item for item in registry if isinstance(item, dict) and isinstance(item.get("name"), str) and isinstance(item.get("endpoint"), str)]
        exact_endpoint = [item for item in entries if item["endpoint"] == requested]
        exact_name = [item for item in entries if item["name"] == requested]
        matches = exact_endpoint or exact_name
        if not matches:
            matches = [item for item in entries if item["name"].casefold() == requested.casefold()]
        if len(matches) == 1:
            return matches[0]
        if len(matches) > 1:
            candidates = ", ".join(f'{item["name"]!r} ({item["endpoint"]})' for item in matches)
            self._fail(line, f"transform {requested!r} is ambiguous; valid candidates: {candidates}")
        available = ", ".join(f'{item["name"]!r} ({item["endpoint"]})' for item in entries) or "none"
        self._fail(line, f"registered transform {requested!r} does not exist (available: {available})")

    def _unique_id(self, raw: str, line: int) -> str:
        node_id = re.sub(r"[^A-Za-z0-9_-]+", "-", raw).strip("-")
        if not node_id:
            self._fail(line, "node name does not produce a valid ID")
        if any(n.get("id") == node_id for n in self.graph["nodes"]):
            self._fail(line, f"node {node_id!r} already exists")
        return node_id

    def _position(self) -> tuple[int, int]:
        index = len(self.graph["nodes"])
        return ((index // 8) * 600, (index % 8) * 220)

    def _add_alias(self, alias: str, node: dict[str, Any], line: int) -> None:
        if alias in self.aliases or alias in self.parameters:
            self._fail(line, f"name {alias!r} is already defined")
        self.graph["nodes"].append(node)
        self.aliases[alias] = node["id"]

    def _find_node(self, name: str, line: int) -> dict[str, Any]:
        node_id = self.aliases.get(name, name)
        node = next((n for n in self.graph["nodes"] if n.get("id") == node_id), None)
        if node is None:
            self._fail(line, f"node {name!r} does not exist")
        return node

    def _parse_ref(self, text: str, line: int) -> Endpoint:
        text = text.strip()
        match = _REF.fullmatch(text)
        if not match:
            self._fail(line, f"invalid endpoint {text!r}; quote ports containing spaces as node.\"Port Name\"")
        name, plain, dotted, bracketed = match.groups()
        port = plain
        encoded = dotted if dotted is not None else bracketed
        if encoded is not None:
            try:
                port = json.loads(f'"{encoded}"')
            except json.JSONDecodeError:
                self._fail(line, f"invalid quoted port in {text!r}")
        if name in self.parameters and port is None:
            return self.parameters[name]
        export_key = f"{name}.{port}" if port is not None else name
        if export_key in self.exports:
            return self.exports[export_key]
        return Endpoint(name, port)

    @staticmethod
    def _interface_ports(node: dict[str, Any], direction: str) -> list[str]:
        kind = node.get("type")
        if kind == "input" and direction == "out":
            return [str(node.get("data", {}).get("field") or "value")]
        if kind == "output" and direction == "in":
            return ["value"]
        key = "outputs" if direction == "out" else "inputs"
        return [str(p.get("name")) for p in node.get("data", {}).get(key, []) if p.get("name") is not None]

    def _resolve(self, ref: Endpoint, direction: str, line: int) -> tuple[dict[str, Any], str]:
        node = self._find_node(ref.node, line)
        ports = self._interface_ports(node, direction)
        if ref.port is None:
            if len(ports) != 1:
                self._fail(line, f"{ref.node!r} has {len(ports)} {direction}put ports; name one explicitly")
            port = ports[0]
        else:
            port = ref.port
        if port not in ports:
            kind = "output" if direction == "out" else "input"
            available = ", ".join(repr(p) for p in ports) or "none"
            self._fail(line, f"{ref.node!r} has no {kind} port {port!r} (available: {available})")
        return node, port

    def _edge(self, source: Endpoint, target: Endpoint, line: int) -> None:
        source_node, source_port = self._resolve(source, "out", line)
        target_node, target_port = self._resolve(target, "in", line)
        if any(e.get("source") == source_node["id"] and e.get("sourceHandle") == source_port and
               e.get("target") == target_node["id"] and e.get("targetHandle") == target_port
               for e in self.graph["edges"]):
            self._fail(line, "connection already exists")
        edge_id = f"e{len(self.graph['edges']) + 1:04d}"
        used = {e.get("id") for e in self.graph["edges"]}
        while edge_id in used:
            edge_id = f"e{int(edge_id[1:]) + 1:04d}"
        self.graph["edges"].append({
            "type": "smoothstep", "markerEnd": {"type": "arrowclosed"},
            "style": {"strokeWidth": 2}, "interactionWidth": 24,
            "id": edge_id, "source": source_node["id"], "target": target_node["id"],
            "sourceHandle": source_port, "targetHandle": target_port,
            "label": "", "data": {"text": ""},
        })

    def _add_input(self, alias: str, rhs: str, line: int) -> None:
        match = re.fullmatch(r'(.+?)(?:\s+as\s+("(?:[^"\\]|\\.)*"))?(?:\s+(persist))?', rhs)
        if not match:
            self._fail(line, "invalid input declaration")
        value_text, label_text, persist = match.groups()
        value = _json_value(value_text.strip(), line)
        if not isinstance(value, (str, int, float, bool)) and value is not None:
            self._fail(line, "input value must be a JSON scalar")
        label = _json_value(label_text, line) if label_text else alias.replace("_", " ").title()
        node_id = self._unique_id(f"{self.prefix}{alias}", line)
        x, y = self._position()
        self._add_alias(alias, _node(node_id, "input", str(label), x, y, interface=alias, value="" if value is None else str(value), persist=bool(persist)), line)

    def _add_output(self, alias: str, label_text: str | None, line: int) -> None:
        label = _json_value(label_text, line) if label_text else alias.replace("_", " ").title()
        node_id = self._unique_id(f"{self.prefix}{alias}", line)
        x, y = self._position()
        self._add_alias(alias, _node(node_id, "output", str(label), x, y, interface=alias), line)

    def _add_dag(self, alias: str, dag_id: str, label_text: str | None, line: int) -> None:
        child = self._load(dag_id, line)
        try:
            interface = graph_interface(child)
        except DAGInterfaceError as exc:
            self._fail(line, f"referenced DAG @{dag_id} has an invalid interface: {exc}")
        inputs, outputs = interface["inputs"], interface["outputs"]
        label = _json_value(label_text, line) if label_text else str(child.get("name") or alias.replace("_", " ").title())
        node_id = self._unique_id(f"{self.prefix}{alias}", line)
        x, y = self._position()
        ports_in = [{"id": _port_id(node_id, "in", name), "name": name} for name in inputs]
        ports_out = [{"id": _port_id(node_id, "out", name), "name": name} for name in outputs]
        self._add_alias(alias, _node(node_id, "dag", str(label), x, y, dagId=dag_id, inputs=ports_in, outputs=ports_out), line)

    def _add_transform(self, alias: str, requested_text: str, line: int) -> None:
        requested = _json_value(requested_text, line)
        if not isinstance(requested, str) or not requested.strip():
            self._fail(line, "transform name or endpoint must be a non-empty string")
        entry = self._resolve_transform(requested.strip(), line)
        inputs = entry.get("inputs", [])
        outputs = entry.get("outputs", [])
        if not isinstance(inputs, list) or not isinstance(outputs, list) or not all(isinstance(name, str) and name for name in [*inputs, *outputs]):
            self._fail(line, f"registry entry for {entry['name']!r} has invalid ports")
        node_id = self._unique_id(f"{self.prefix}{alias}", line)
        x, y = self._position()
        ports_in = [{"id": _port_id(node_id, "in", name), "name": name} for name in inputs]
        ports_out = [{"id": _port_id(node_id, "out", name), "name": name} for name in outputs]
        self._add_alias(alias, _node(node_id, "transform", entry["name"], x, y, endpoint=entry["endpoint"], inputs=ports_in, outputs=ports_out), line)

    def _extract_templates(self, statements: list[tuple[int, str]]) -> list[tuple[int, str]]:
        outside: list[tuple[int, str]] = []
        i = 0
        while i < len(statements):
            line, text = statements[i]
            match = re.fullmatch(rf"template\s+({_NAME})\s*\(([^)]*)\)\s*\{{", text)
            if not match:
                outside.append((line, text)); i += 1; continue
            name, raw_params = match.groups()
            if name in self.templates:
                self._fail(line, f"template {name!r} is already defined")
            params = [p.strip() for p in raw_params.split(",") if p.strip()]
            if any(not re.fullmatch(_NAME, p) for p in params) or len(params) != len(set(params)):
                self._fail(line, "template parameters must be unique names")
            body: list[tuple[int, str]] = []
            i += 1
            while i < len(statements) and statements[i][1] != "}":
                if statements[i][1].startswith("template "):
                    self._fail(statements[i][0], "nested templates are not supported")
                body.append(statements[i]); i += 1
            if i == len(statements):
                self._fail(line, f"template {name!r} has no closing }}")
            self.templates[name] = Template(name, params, body)
            i += 1
        return outside

    def _instantiate(self, alias: str, name: str, raw_args: str, line: int) -> None:
        template = self.templates[name]
        args = [part.strip() for part in raw_args.split(",") if part.strip()]
        if len(args) != len(template.params):
            self._fail(line, f"template {name!r} expects {len(template.params)} arguments, got {len(args)}")
        endpoints = [self._parse_ref(arg, line) for arg in args]
        child = Compiler(self.dags_dir, self.graph, self.registry_file)
        child.templates = self.templates
        child.aliases = dict(self.aliases)
        child.parameters = dict(zip(template.params, endpoints))
        child.prefix = f"{self.prefix}{alias}-"
        child.compile_statements(template.body, allow_graph_commands=False)
        self.graph = child.graph
        # Retain caller aliases plus exported template boundary only.
        for key, endpoint in child.exports.items():
            if "." not in key:
                self.exports[f"{alias}.{key}"] = endpoint
        self._reindex()
        # Reconstruct aliases belonging to the caller and a usable template name.
        for node in self.graph["nodes"]:
            node_id = str(node.get("id", ""))
            self.aliases.setdefault(node_id, node_id)

    def compile_statements(self, statements: list[tuple[int, str]], allow_graph_commands: bool = True) -> None:
        statements = self._extract_templates(statements)
        for line, text in statements:
            if text == "}":
                self._fail(line, "unexpected }")
            match = re.fullmatch(r"(?:graph|name)\s+(.+)", text)
            if match:
                if not allow_graph_commands: self._fail(line, "graph metadata is not allowed inside templates")
                name = _json_value(match.group(1), line)
                if not isinstance(name, str): self._fail(line, "graph name must be a string")
                self.graph["name"] = name; continue
            match = re.fullmatch(r"use\s+@?([A-Za-z0-9_-]+)", text)
            if match:
                if not allow_graph_commands: self._fail(line, "use is not allowed inside templates")
                self.graph = copy.deepcopy(self._load(match.group(1), line)); self._reindex(); continue
            match = re.fullmatch(rf"input\s+({_NAME})\s*=\s*(.+)", text)
            if match:
                self._add_input(match.group(1), match.group(2), line); continue
            match = re.fullmatch(rf"input\s+({_NAME})", text)
            if match:
                self._add_input(match.group(1), '""', line); continue
            match = re.fullmatch(rf"output\s+({_NAME})(?:\s+as\s+(" + r'"(?:[^"\\]|\\.)*"' + r"))?", text)
            if match:
                self._add_output(match.group(1), match.group(2), line); continue
            match = re.fullmatch(rf"({_NAME})\s*=\s*@([A-Za-z0-9_-]+)(?:\s+as\s+(" + r'"(?:[^"\\]|\\.)*"' + r"))?", text)
            if match:
                self._add_dag(match.group(1), match.group(2), match.group(3), line); continue
            match = re.fullmatch(rf"({_NAME})\s*=\s*transform\s+(" + r'"(?:[^"\\]|\\.)*"' + r")", text)
            if match:
                self._add_transform(match.group(1), match.group(2), line); continue
            match = re.fullmatch(rf"({_NAME})\s*=\s*({_NAME})\s*\((.*)\)", text)
            if match and match.group(2) in self.templates:
                self._instantiate(match.group(1), match.group(2), match.group(3), line); continue
            match = re.fullmatch(rf"export\s+({_NAME})\s*=\s*(.+)", text)
            if match:
                ref = self._parse_ref(match.group(2), line)
                node, port = self._resolve(ref, "out", line)
                self.exports[match.group(1)] = Endpoint(node["id"], port); continue
            match = re.fullmatch(r"remove\s+(.+)", text)
            if match:
                ref = self._parse_ref(match.group(1), line)
                if ref.port is not None: self._fail(line, "remove expects a node, not a port")
                node = self._find_node(ref.node, line); node_id = node["id"]
                self.graph["nodes"] = [n for n in self.graph["nodes"] if n.get("id") != node_id]
                self.graph["edges"] = [e for e in self.graph["edges"] if e.get("source") != node_id and e.get("target") != node_id]
                self.aliases.pop(ref.node, None); continue
            match = re.fullmatch(r"disconnect\s+(.+?)\s*->\s*(.+)", text)
            if match:
                src = self._parse_ref(match.group(1), line); dst = self._parse_ref(match.group(2), line)
                sn, sp = self._resolve(src, "out", line); tn, tp = self._resolve(dst, "in", line)
                before = len(self.graph["edges"])
                self.graph["edges"] = [e for e in self.graph["edges"] if not (e.get("source") == sn["id"] and e.get("sourceHandle") == sp and e.get("target") == tn["id"] and e.get("targetHandle") == tp)]
                if len(self.graph["edges"]) == before: self._fail(line, "connection does not exist")
                continue
            match = re.fullmatch(rf"set\s+({_NAME})\.({_NAME})\s*=\s*(.+)", text)
            if match:
                node = self._find_node(match.group(1), line); key = match.group(2); value = _json_value(match.group(3), line)
                if key in {"x", "y"}:
                    if not isinstance(value, (int, float)): self._fail(line, f"{key} must be numeric")
                    node.setdefault("position", {})[key] = value
                elif key in {"label", "interface", "endpoint", "dagId", "field", "value", "persist"}:
                    node.setdefault("data", {})[key] = value
                else: self._fail(line, f"property {key!r} is not configurable")
                continue
            match = re.fullmatch(r"(.+?)\s*->\s*output\s+([A-Za-z_][A-Za-z0-9_-]*)(?:\s+as\s+(" + r'"(?:[^"\\]|\\.)*"' + r"))?", text)
            if match:
                alias = match.group(2)
                if alias not in self.aliases: self._add_output(alias, match.group(3), line)
                self._edge(self._parse_ref(match.group(1), line), Endpoint(alias), line); continue
            match = re.fullmatch(r"(.+?)\s*->\s*(.+)", text)
            if match:
                self._edge(self._parse_ref(match.group(1), line), self._parse_ref(match.group(2), line), line); continue
            self._fail(line, f"unrecognized statement: {text}")

    def validate(self) -> None:
        try:
            graph_interface(self.graph)
        except DAGInterfaceError as exc:
            raise FlowTextDSLError(f"resulting graph has an invalid public interface: {exc}") from None
        nodes = {str(n.get("id")): n for n in self.graph["nodes"]}
        if len(nodes) != len(self.graph["nodes"]):
            raise FlowTextDSLError("resulting graph contains duplicate node IDs")
        indegree = {node_id: 0 for node_id in nodes}
        outgoing = {node_id: [] for node_id in nodes}
        for node_id, node in nodes.items():
            if node.get("type") == "dag":
                dag_id = str(node.get("data", {}).get("dagId") or "")
                self._load(dag_id, 0)
        for edge in self.graph["edges"]:
            source, target = edge.get("source"), edge.get("target")
            if source not in nodes or target not in nodes:
                raise FlowTextDSLError(f"edge {edge.get('id')!r} references a missing node")
            source_port, target_port = edge.get("sourceHandle"), edge.get("targetHandle")
            if source_port not in self._interface_ports(nodes[source], "out"):
                raise FlowTextDSLError(f"edge {edge.get('id')!r} references missing output port {source_port!r} on {source!r}")
            if target_port not in self._interface_ports(nodes[target], "in"):
                raise FlowTextDSLError(f"edge {edge.get('id')!r} references missing input port {target_port!r} on {target!r}")
            indegree[target] += 1; outgoing[source].append(target)
        queue = [node_id for node_id, degree in indegree.items() if degree == 0]
        visited = 0
        while queue:
            current = queue.pop(0); visited += 1
            for target in outgoing[current]:
                indegree[target] -= 1
                if indegree[target] == 0: queue.append(target)
        if visited != len(nodes):
            raise FlowTextDSLError("resulting graph contains a cycle")

    def layout_execution_waves(self) -> None:
        """Place nodes in stable, non-overlapping columns by dependency depth."""
        nodes = {str(node.get("id")): node for node in self.graph["nodes"]}
        incoming = {node_id: [] for node_id in nodes}
        indegree = {node_id: 0 for node_id in nodes}
        outgoing = {node_id: [] for node_id in nodes}
        for edge in self.graph["edges"]:
            source, target = str(edge.get("source")), str(edge.get("target"))
            incoming[target].append(source)
            indegree[target] += 1
            outgoing[source].append(target)

        order_index = {node_id: index for index, node_id in enumerate(nodes)}
        queue = sorted((node_id for node_id, degree in indegree.items() if degree == 0), key=order_index.get)
        levels: dict[str, int] = {}
        while queue:
            current = queue.pop(0)
            levels[current] = 0 if not incoming[current] else max(levels[source] for source in incoming[current]) + 1
            for target in outgoing[current]:
                indegree[target] -= 1
                if indegree[target] == 0:
                    queue.append(target)
                    queue.sort(key=order_index.get)

        waves: dict[int, list[str]] = {}
        for node_id in nodes:
            waves.setdefault(levels[node_id], []).append(node_id)
        for level, node_ids in waves.items():
            for row, node_id in enumerate(node_ids):
                nodes[node_id]["position"] = {"x": level * 440, "y": row * 340}

    def compile(self, source: str) -> dict[str, Any]:
        self.compile_statements(_source_lines(source))
        self.validate()
        self.layout_execution_waves()
        return self.graph


def compile_flowtext(source: str, *, dags_dir: Path = DAGS_DIR, base_graph: dict[str, Any] | None = None, registry_file: Path = REGISTRY_FILE) -> dict[str, Any]:
    return Compiler(dags_dir, base_graph, registry_file).compile(source)


def graph_to_xml(graph: dict[str, Any]) -> str:
    q = lambda value: escape(str(value if value is not None else ""), quote=True)
    lines = [f'<flow dagId="{q(graph.get("dagId", ""))}">', "  <nodes>"]
    for node in graph.get("nodes", []):
        data, pos = node.get("data", {}), node.get("position", {})
        attrs = f'id="{q(node.get("id"))}" type="{q(node.get("type"))}" x="{q(pos.get("x", 0))}" y="{q(pos.get("y", 0))}" label="{q(data.get("label"))}" interface="{q(data.get("interface"))}" endpoint="{q(data.get("endpoint"))}" dagId="{q(data.get("dagId"))}" field="{q(data.get("field"))}" value="{q(data.get("value"))}" persist="{str(bool(data.get("persist"))).lower()}"'
        inputs = "".join(f'<port id="{q(p.get("id"))}" name="{q(p.get("name"))}"/>' for p in data.get("inputs", []))
        outputs = "".join(f'<port id="{q(p.get("id"))}" name="{q(p.get("name"))}"/>' for p in data.get("outputs", []))
        lines += [f"    <node {attrs}>", f"      <inputs>{inputs}</inputs>", f"      <outputs>{outputs}</outputs>", "    </node>"]
    lines += ["  </nodes>", "  <edges>"]
    for edge in graph.get("edges", []):
        lines.append(f'    <edge id="{q(edge.get("id"))}" source="{q(edge.get("source"))}" sourceHandle="{q(edge.get("sourceHandle"))}" target="{q(edge.get("target"))}" targetHandle="{q(edge.get("targetHandle"))}" text="{q(edge.get("data", {}).get("text", edge.get("label", "")))}"/>')
    lines += ["  </edges>", "</flow>"]
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Compile FlowText DSL to graph JSON or XML")
    parser.add_argument("source", type=Path)
    parser.add_argument("-o", "--output", type=Path)
    parser.add_argument("--xml", action="store_true")
    parser.add_argument("--dags-dir", type=Path, default=DAGS_DIR)
    parser.add_argument("--registry", type=Path, default=REGISTRY_FILE)
    args = parser.parse_args(argv)
    try:
        graph = compile_flowtext(args.source.read_text(encoding="utf-8"), dags_dir=args.dags_dir, registry_file=args.registry)
        rendered = graph_to_xml(graph) if args.xml else json.dumps(graph, indent=2, ensure_ascii=False)
        if args.output: args.output.write_text(rendered + "\n", encoding="utf-8")
        else: print(rendered)
        return 0
    except (OSError, FlowTextDSLError) as exc:
        print(f"flowtext-dsl: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
