from __future__ import annotations

import json
import secrets
from queue import Queue
from threading import Thread

from flask import Response, current_app, jsonify, request, send_from_directory

from flowtext.dags.interfaces import DAGInterfaceError, graph_interface
from flowtext.dags.executor import execute_graph
from flowtext.dsl.compiler import FlowTextDSLError, compile_flowtext, graph_to_xml
from flowtext.config import FRONTEND_DIST_DIR
from flowtext.storage import DAGS_DIR, GRAPH_FILE, REGISTRY_FILE, dag_file, read_json, write_json
from flowtext.workspace import WorkspaceError, apply_workspace_patch, list_workspace, workspace_revision


def register_routes(app):
    app.get("/api/graph")(get_graph)
    app.put("/api/graph")(save_graph)
    app.get("/api/dags/<dag_id>")(get_dag)
    app.get("/api/dags")(list_dags)
    app.patch("/api/dags/<dag_id>")(rename_dag)
    app.delete("/api/dags/<dag_id>")(delete_dag)
    app.get("/api/registry")(get_registry)
    app.post("/api/dsl/compile")(compile_dsl)
    app.get("/api/workspace")(get_workspace)
    app.post("/api/workspace/patch")(patch_workspace)
    app.put("/api/registry")(save_registry)
    app.post("/api/run")(run_graph)
    app.post("/api/run/stream")(stream_graph)
    app.get("/<path:path>")(frontend)
    app.get("/")(frontend)


def get_graph():
    return jsonify(read_json(GRAPH_FILE, {"nodes": [], "edges": []}))


def save_graph():
    body = request.get_json(force=True)
    if not isinstance(body, dict) or not isinstance(body.get("nodes"), list) or not isinstance(body.get("edges"), list):
        return jsonify(error="Graph must contain nodes and edges arrays."), 400
    try:
        graph_interface(body)
    except DAGInterfaceError as exc:
        return jsonify(error=str(exc)), 400
    dag_id = str(body.get("dagId") or new_dag_id())
    path = dag_file(dag_id)
    if path is None:
        return jsonify(error="Invalid DAG ID."), 400
    saved = {**body, "dagId": dag_id}
    write_json(GRAPH_FILE, saved)
    write_json(path, saved)
    return jsonify(ok=True, dagId=dag_id)


def new_dag_id():
    """Generate a compact permanent ID without replacing an existing DAG."""
    alphabet = "23456789abcdefghjkmnpqrstuvwxyz"
    for _ in range(100):
        dag_id = "".join(secrets.choice(alphabet) for _ in range(5))
        path = dag_file(dag_id)
        if path is not None and not path.exists():
            return dag_id
    raise RuntimeError("Could not allocate a unique DAG ID.")


def get_dag(dag_id):
    path = dag_file(dag_id)
    if path is None or not path.exists():
        return jsonify(error=f"DAG {dag_id} was not found."), 404
    graph = read_json(path, None)
    if not isinstance(graph, dict) or not isinstance(graph.get("nodes"), list) or not isinstance(graph.get("edges"), list):
        return jsonify(error=f"DAG {dag_id} is malformed."), 422
    try:
        graph_interface(graph)
    except DAGInterfaceError as exc:
        return jsonify(error=f"DAG {dag_id} has an invalid public interface: {exc}"), 422
    return jsonify(graph)


def list_dags():
    items = []
    for path in sorted(DAGS_DIR.glob("*.json")) if DAGS_DIR.exists() else []:
        graph = read_json(path, None)
        if not isinstance(graph, dict):
            continue
        dag_id = str(graph.get("dagId") or path.stem)
        nodes = graph.get("nodes", []) if isinstance(graph.get("nodes"), list) else []
        try:
            interface = graph_interface(graph)
        except DAGInterfaceError:
            continue
        items.append({
            "dagId": dag_id,
            "name": str(graph.get("name") or f"DAG {dag_id}"),
            "nodeCount": len(nodes),
            "inputs": interface["inputs"],
            "outputs": interface["outputs"],
        })
    return jsonify(items)


def rename_dag(dag_id):
    path = dag_file(dag_id)
    if path is None or not path.exists():
        return jsonify(error=f"DAG {dag_id} was not found."), 404
    body = request.get_json(force=True) or {}
    name = str(body.get("name") or "").strip()
    if not name:
        return jsonify(error="DAG name is required."), 400
    graph = read_json(path, None)
    if not isinstance(graph, dict):
        return jsonify(error=f"DAG {dag_id} is malformed."), 422
    graph["name"] = name
    write_json(path, graph)
    current = read_json(GRAPH_FILE, {})
    if current.get("dagId") == dag_id:
        current["name"] = name
        write_json(GRAPH_FILE, current)
    return jsonify(ok=True, dagId=dag_id, name=name)


def delete_dag(dag_id):
    path = dag_file(dag_id)
    if path is None or not path.exists():
        return jsonify(error=f"DAG {dag_id} was not found."), 404
    path.unlink()
    return jsonify(ok=True, dagId=dag_id)


def get_registry():
    return jsonify(read_json(REGISTRY_FILE, []))


def compile_dsl():
    body = request.get_json(force=True) or {}
    source = body.get("source")
    if not isinstance(source, str):
        return jsonify(error="source must be text"), 400
    base_graph = body.get("graph")
    if base_graph is not None and (not isinstance(base_graph, dict) or not isinstance(base_graph.get("nodes"), list) or not isinstance(base_graph.get("edges"), list)):
        return jsonify(error="graph must contain nodes and edges arrays"), 400
    try:
        graph = compile_flowtext(source, base_graph=base_graph)
    except FlowTextDSLError as exc:
        return jsonify(error=str(exc)), 400
    return jsonify(graph=graph, xml=graph_to_xml(graph))


def get_workspace():
    try:
        return jsonify(revision=workspace_revision(), files=list_workspace("**/*").splitlines())
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 400


def patch_workspace():
    body = request.get_json(force=True) or {}
    if not isinstance(body, dict):
        return jsonify(error="request body must be an object"), 400
    try:
        revision = apply_workspace_patch(body.get("patch"), body.get("base"))
        return jsonify(ok=True, revision=revision)
    except (WorkspaceError, OSError) as exc:
        return jsonify(error=str(exc)), 409


def save_registry():
    body = request.get_json(force=True)
    if not isinstance(body, list):
        return jsonify(error="Registry must be an array."), 400
    cleaned = []
    for item in body:
        if not item.get("name") or not str(item.get("endpoint", "")).startswith("/"):
            return jsonify(error="Every entry needs a name and an endpoint beginning with /."), 400
        cleaned.append({
            "name": str(item["name"]), "endpoint": str(item["endpoint"]),
            "inputs": [str(x) for x in item.get("inputs", []) if str(x).strip()],
            "outputs": [str(x) for x in item.get("outputs", []) if str(x).strip()],
        })
    write_json(REGISTRY_FILE, cleaned)
    return jsonify(ok=True)


def run_graph():
    graph = request.get_json(force=True)
    payload, status = execute_graph(graph, current_app.test_client())
    return jsonify(payload), status


def stream_graph():
    graph = request.get_json(force=True)
    app = current_app._get_current_object()
    events = Queue()

    def work():
        try:
            with app.app_context(), app.test_client() as client:
                payload, status = execute_graph(graph, client, events.put)
                events.put({"type": "result", "status": status, **payload})
        except Exception:
            app.logger.exception("Graph execution failed")
            events.put({"type": "result", "status": 500, "error": "Graph execution failed. Check the server logs."})
        finally:
            events.put(None)

    Thread(target=work, daemon=True).start()

    def stream():
        while (event := events.get()) is not None:
            yield json.dumps(event) + "\n"

    return Response(stream(), mimetype="application/x-ndjson", headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})


def frontend(path=""):
    candidate = FRONTEND_DIST_DIR / path
    if path and candidate.is_file():
        return send_from_directory(FRONTEND_DIST_DIR, path)
    if (FRONTEND_DIST_DIR / "index.html").exists():
        return send_from_directory(FRONTEND_DIST_DIR, "index.html")
    return "Frontend not built. Run npm install && npm run build in frontend/.", 503
