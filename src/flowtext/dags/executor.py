from __future__ import annotations

from concurrent.futures import ThreadPoolExecutor
from threading import Lock
from typing import Any
from uuid import uuid4

from flowtext.dags.interfaces import graph_interface as stable_graph_interface, interface_name
from flowtext.storage import REGISTRY_FILE, read_json, registry_entry, write_json


def _interface_name(node, kind):
    return interface_name(node)


def graph_interface(graph):
    """INPUT and OUTPUT nodes are the sole public interface of a DAG."""
    return stable_graph_interface(graph)


def _collect_inputs(incoming, values):
    """Collect edge values by target handle, preserving graph edge order.

    A single contribution keeps its original text. Repeated handles are wrapped
    with stable source-node/source-handle provenance and concatenated.
    """
    grouped = {}
    edge_values = {}
    for edge in incoming:
        source_handle = edge.get("sourceHandle", "output")
        text = values.get(edge["source"], {}).get(source_handle, edge.get("data", {}).get("text", ""))
        edge_values[edge["id"]] = text
        target_handle = edge.get("targetHandle", "input")
        grouped.setdefault(target_handle, []).append((edge, text))
    inputs = {}
    for target_handle, contributions in grouped.items():
        if len(contributions) == 1:
            inputs[target_handle] = contributions[0][1]
            continue
        inputs[target_handle] = "\n\n".join(
            f"[SOURCE: {edge.get('source')}.{edge.get('sourceHandle', 'output')}]\n{text}"
            for edge, text in contributions
        )
    return inputs, edge_values


def execute_graph(graph, client, emit=lambda event: None):
    """Execute the DAG through local endpoints and return a payload and status."""
    context = {"definitions": {}, "invocations": [], "lock": Lock()}
    payload, status = _execute_graph(graph, client, emit, context, {}, graph.get("dagId") or "root", None, ())
    payload["dagDefinitions"] = context["definitions"]
    payload["dagInvocations"] = context["invocations"]
    return payload, status


def _load_dag(client, dag_id):
    response = client.get(f"/api/dags/{dag_id}")
    payload = response.get_json(silent=True) or {}
    if response.status_code >= 400:
        return None, payload.get("error", f"Could not load DAG {dag_id}.")
    if not isinstance(payload.get("nodes"), list) or not isinstance(payload.get("edges"), list):
        return None, f"DAG {dag_id} is malformed."
    return payload, None


def _execute_graph(graph, client, emit, context, input_values, dag_id, parent_invocation_id, ancestry):
    try:
        stable_graph_interface(graph)
    except ValueError as exc:
        return {"error": f"DAG {dag_id} has an invalid public interface: {exc}"}, 400
    if dag_id in ancestry:
        chain = " -> ".join([*ancestry, dag_id])
        return {"error": f"Recursive DAG reference detected: {chain}"}, 400
    ancestry = (*ancestry, dag_id)
    invocation_id = uuid4().hex
    invocation = {"id": invocation_id, "dagId": dag_id, "parentInvocationId": parent_invocation_id, "inputs": dict(input_values), "outputs": {}, "values": {}, "status": "running"}
    with context["lock"]:
        context["invocations"].append(invocation)
        if dag_id not in context["definitions"]:
            context["definitions"][dag_id] = graph
    nodes = {n["id"]: n for n in graph.get("nodes", [])}
    edges = graph.get("edges", [])
    indegree = {node_id: 0 for node_id in nodes}
    outgoing = {node_id: [] for node_id in nodes}
    for edge in edges:
        if edge.get("source") in nodes and edge.get("target") in nodes:
            indegree[edge["target"]] += 1
            outgoing[edge["source"]].append(edge)
    queue = [node_id for node_id, degree in indegree.items() if degree == 0]
    order = []
    while queue:
        current = queue.pop(0)
        order.append(current)
        for edge in outgoing[current]:
            indegree[edge["target"]] -= 1
            if indegree[edge["target"]] == 0:
                queue.append(edge["target"])
    if len(order) != len(nodes):
        invocation["status"] = "failed"
        return {"error": "The graph contains a cycle."}, 400

    values: dict[str, dict[str, str]] = {}
    skipped: set[str] = set()
    node_states: dict[str, str] = {node_id: "pending" for node_id in nodes}
    updates: dict[str, Any] = {}
    edge_values = {}
    edge_transfers = {}
    incoming_by_node = {node_id: [e for e in edges if e.get("target") == node_id] for node_id in nodes}
    levels = {}
    for node_id in order:
        incoming_sources = [e["source"] for e in incoming_by_node[node_id] if e.get("source") in nodes]
        levels[node_id] = 0 if not incoming_sources else max(levels[source] for source in incoming_sources) + 1

    def execute_node(node_id):
        node = nodes[node_id]
        data = node.get("data", {})
        kind = node.get("type")
        incoming = incoming_by_node[node_id]
        optional_ports = {
            str(port.get("name")) for port in data.get("inputs", [])
            if isinstance(port, dict) and port.get("optional") is True
        }
        blocked_edges = [
            edge for edge in incoming
            if node_states.get(edge.get("source")) == "skipped"
            and edge.get("targetHandle", "input") not in optional_ports
            and edge.get("data", {}).get("optional") is not True
        ]
        if blocked_edges:
            skipped.add(node_id)
            node_states[node_id] = "skipped"
            updates[node_id] = {"skipped": True}
            for edge in incoming:
                if node_states.get(edge.get("source")) == "skipped":
                    if edge_transfers.get(edge["id"]) is not False:
                        edge_transfers[edge["id"]] = False
                        emit({"type": "edge", "edgeId": edge["id"], "transferred": False})
            for edge in outgoing[node_id]:
                if edge_transfers.get(edge["id"]) is not False:
                    edge_transfers[edge["id"]] = False
                    emit({"type": "edge", "edgeId": edge["id"], "transferred": False})
            emit({"type": "node-skipped", "nodeId": node_id, "update": updates[node_id]})
            return None

        node_states[node_id] = "running"
        emit({"type": "node-start", "nodeId": node_id})
        live_incoming = [edge for edge in incoming if edge.get("source") not in skipped]
        inputs, incoming_edge_values = _collect_inputs(live_incoming, values)
        for edge in live_incoming:
            text = incoming_edge_values[edge["id"]]
            edge_values[edge["id"]] = text
            edge_transfers[edge["id"]] = True
            emit({"type": "edge", "edgeId": edge["id"], "text": text, "transferred": True})
        if kind == "input":
            interface_name = _interface_name(node, "input")
            field = str(data.get("field") or "value")
            outputs = {field: str(input_values.get(interface_name, data.get("value", "")))}
            updates[node_id] = {"value": data.get("value", "") if data.get("persist") else ""}
        elif kind == "output":
            outputs = inputs
            updates[node_id] = {"value": "\n".join(str(v) for v in inputs.values())}
        elif kind == "transform":
            endpoint = data.get("endpoint", "")
            if not endpoint.startswith("/"):
                return ({"error": f"Invalid endpoint on {data.get('label', node_id)}", "nodeId": node_id}, 400)
            node_client = client.application.test_client() if getattr(client, "application", None) else client
            result = node_client.post(endpoint, json={"inputs": inputs})
            payload = result.get_json(silent=True) or {}
            if result.status_code >= 400:
                return ({"error": payload.get("error", f"{endpoint} returned {result.status_code}"), "nodeId": node_id}, result.status_code)
            if payload.get("skipped") is True:
                skipped.add(node_id)
                node_states[node_id] = "skipped"
                updates[node_id] = {"skipped": True}
                for edge in outgoing[node_id]:
                    if edge_transfers.get(edge["id"]) is not False:
                        edge_transfers[edge["id"]] = False
                        emit({"type": "edge", "edgeId": edge["id"], "transferred": False})
                emit({"type": "node-skipped", "nodeId": node_id, "update": updates[node_id]})
                return None
            outputs = payload.get("outputs", payload)
            if not registry_entry(endpoint):
                with context["lock"]:
                    if not registry_entry(endpoint):
                        registry = read_json(REGISTRY_FILE, [])
                        registry.append({"name": endpoint.rsplit("/", 1)[-1].replace("-", " ").title(), "endpoint": endpoint, "inputs": list(inputs), "outputs": list(outputs)})
                        write_json(REGISTRY_FILE, registry)
        elif kind == "dag":
            referenced_id = str(data.get("dagId", "")).strip()
            if not referenced_id:
                return ({"error": f"Missing DAG ID on {data.get('label', node_id)}", "nodeId": node_id}, 400)
            node_client = client.application.test_client() if getattr(client, "application", None) else client
            nested, error = _load_dag(node_client, referenced_id)
            if error:
                return ({"error": f"DAG {dag_id}, node {data.get('label') or node_id}, references {error}", "nodeId": node_id}, 404)
            nested_payload, nested_status = _execute_graph(nested, node_client, lambda event: None, context, inputs, referenced_id, invocation_id, ancestry)
            if nested_status >= 400:
                return ({**nested_payload, "nodeId": node_id}, nested_status)
            outputs = nested_payload["graphOutputs"]
        else:
            outputs = {}
        values[node_id] = {str(k): str(v) for k, v in outputs.items()}
        updates.setdefault(node_id, {})["lastOutputs"] = values[node_id]
        node_states[node_id] = "complete"
        emit({"type": "node-complete", "nodeId": node_id, "update": updates[node_id]})
        return None

    for level in range(max(levels.values(), default=-1) + 1):
        wave = [node_id for node_id in order if levels[node_id] == level]
        with ThreadPoolExecutor(max_workers=max(1, min(len(wave), 32))) as pool:
            results = list(pool.map(execute_node, wave))
        failure = next((result for result in results if result is not None), None)
        if failure:
            invocation["status"] = "failed"
            return failure
    graph_outputs = {}
    for node in nodes.values():
        if node.get("type") == "output":
            result = values.get(node["id"], {})
            graph_outputs[_interface_name(node, "output")] = next(iter(result.values()), "")
    invocation.update({"outputs": graph_outputs, "values": values, "edgeValues": edge_values, "edgeTransfers": edge_transfers, "nodeStates": node_states, "skipped": sorted(skipped), "status": "complete"})
    return {"ok": True, "values": values, "updates": updates, "order": order, "nodeStates": node_states, "skipped": sorted(skipped), "edgeValues": edge_values, "edgeTransfers": edge_transfers, "graphOutputs": graph_outputs}, 200
