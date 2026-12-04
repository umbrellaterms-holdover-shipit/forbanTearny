import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from flask import Flask, jsonify, request

from flowtext.dags.executor import execute_graph
from flowtext.web.routes import new_dag_id, register_routes
from flowtext.storage import read_json, write_json


def passthrough_graph(dag_id, child_id=None):
    middle = ({"id": "nested", "type": "dag", "data": {"label": "child", "dagId": child_id}}
              if child_id else {"id": "echo", "type": "transform", "data": {"endpoint": "/test/echo"}})
    return {
        "dagId": dag_id,
        "nodes": [
            {"id": "input", "type": "input", "data": {"interface": "text", "label": "Display Text", "field": "value", "value": ""}},
            middle,
            {"id": "output", "type": "output", "data": {"interface": "result", "label": "Display Result"}},
        ],
        "edges": [
            {"id": "in", "source": "input", "sourceHandle": "value", "target": middle["id"], "targetHandle": "text"},
            {"id": "out", "source": middle["id"], "sourceHandle": "result" if child_id else "text", "target": "output", "targetHandle": "value"},
        ],
    }


class DagTransformTests(unittest.TestCase):
    def setUp(self):
        self.app = Flask(__name__)
        register_routes(self.app)
        self.app.add_url_rule("/test/echo", view_func=lambda: jsonify(outputs={"text": request.json["inputs"]["text"]}), methods=["POST"])
        self.graphs = {"a": passthrough_graph("a"), "b": passthrough_graph("b", "a"), "c": passthrough_graph("c", "b")}
        self.app.view_functions["get_dag"] = lambda dag_id: (jsonify(self.graphs[dag_id]) if dag_id in self.graphs else (jsonify(error="missing"), 404))

    def execute(self, graph, value="hello"):
        graph = {**graph, "nodes": [({**n, "data": {**n["data"], "value": value}} if n["type"] == "input" else n) for n in graph["nodes"]]}
        with self.app.test_client() as client, patch("flowtext.dags.executor.registry_entry", return_value=True):
            return execute_graph(graph, client)

    def test_recursive_nesting_and_snapshots(self):
        payload, status = self.execute(self.graphs["c"])
        self.assertEqual(status, 200)
        self.assertEqual(payload["graphOutputs"], {"result": "hello"})
        self.assertEqual(set(payload["dagDefinitions"]), {"a", "b", "c"})
        self.assertEqual([x["dagId"] for x in payload["dagInvocations"]], ["c", "b", "a"])
        self.assertEqual(payload["dagInvocations"][-1]["inputs"], {"text": "hello"})

    def test_repeated_definition_is_snapshotted_once(self):
        graph = passthrough_graph("root", "a")
        # A second independent invocation is sufficient to verify definition de-duplication.
        graph["nodes"].insert(2, {"id": "nested2", "type": "dag", "data": {"dagId": "a"}})
        graph["edges"] = [graph["edges"][0], {"id": "in2", "source": "input", "sourceHandle": "value", "target": "nested2", "targetHandle": "text"}, graph["edges"][1]]
        payload, status = self.execute(graph)
        self.assertEqual(status, 200)
        self.assertEqual(set(payload["dagDefinitions"]), {"root", "a"})
        self.assertEqual(sum(x["dagId"] == "a" for x in payload["dagInvocations"]), 2)

    def test_recursive_reference_fails_cleanly(self):
        self.graphs["a"] = passthrough_graph("a", "a")
        payload, status = self.execute(self.graphs["a"])
        self.assertEqual(status, 400)
        self.assertIn("Recursive DAG reference", payload["error"])

    def test_missing_reference_fails_cleanly(self):
        payload, status = self.execute(passthrough_graph("root", "missing"))
        self.assertEqual(status, 404)
        self.assertIn("DAG root, node child, references missing", payload["error"])

    def test_generated_dag_ids_are_five_characters(self):
        dag_id = new_dag_id()
        self.assertEqual(len(dag_id), 5)
        self.assertTrue(dag_id.isalnum())

    def test_dag_registry_list_rename_and_delete(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            graph_path = root / "abcde.json"
            write_json(graph_path, {**passthrough_graph("abcde"), "name": "First name"})
            with patch("flowtext.web.routes.DAGS_DIR", root), patch("flowtext.web.routes.GRAPH_FILE", root / "current.json"), patch("flowtext.web.routes.dag_file", side_effect=lambda dag_id: root / f"{dag_id}.json"):
                client = self.app.test_client()
                listing = client.get("/api/dags").get_json()
                self.assertEqual(listing[0]["name"], "First name")
                self.assertEqual(listing[0]["inputs"], ["text"])
                self.assertEqual(listing[0]["outputs"], ["result"])
                renamed = client.patch("/api/dags/abcde", json={"name": "Renamed"})
                self.assertEqual(renamed.status_code, 200)
                self.assertEqual(read_json(graph_path, {})["name"], "Renamed")
                self.assertEqual(client.delete("/api/dags/abcde").status_code, 200)
                self.assertEqual(client.get("/api/dags/abcde").status_code, 404)


if __name__ == "__main__":
    unittest.main()
