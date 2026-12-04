import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from flask import Flask, jsonify, request

from flowtext.dags.executor import execute_graph
from flowtext.dags.migration import apply_migration, plan_migration


def write(path, graph):
    path.write_text(json.dumps(graph), encoding="utf-8")


class DAGInterfaceMigrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.root = Path(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def test_dry_plan_rewrites_boundaries_parent_ports_and_edges(self):
        child_path = self.root / "child.json"
        parent_path = self.root / "parent.json"
        write(child_path, {
            "dagId": "child", "nodes": [
                {"id": "analyze_instruction", "type": "input", "data": {"label": "Analyze Instruction", "field": "value"}},
                {"id": "final_result", "type": "output", "data": {"label": "Final Hypothesis"}},
            ], "edges": [],
        })
        write(parent_path, {
            "dagId": "parent", "nodes": [
                {"id": "source", "type": "input", "data": {"label": "Source", "field": "value"}},
                {"id": "worker", "type": "dag", "data": {"dagId": "child", "inputs": [{"id": "old-in", "name": "Analyze Instruction"}], "outputs": [{"id": "old-out", "name": "Final Hypothesis"}]}},
                {"id": "result", "type": "output", "data": {"label": "Result"}},
            ], "edges": [
                {"id": "in", "source": "source", "sourceHandle": "value", "target": "worker", "targetHandle": "Analyze Instruction"},
                {"id": "out", "source": "worker", "sourceHandle": "Final Hypothesis", "target": "result", "targetHandle": "value"},
            ],
        })
        plan = plan_migration(self.root)
        self.assertEqual([], plan.conflicts)
        self.assertEqual(2, len(plan.changed))
        self.assertNotIn("interface", json.loads(child_path.read_text())["nodes"][0]["data"])
        migrated = plan.changed[parent_path]
        worker = migrated["nodes"][1]
        self.assertEqual(["analyze_instruction"], [p["name"] for p in worker["data"]["inputs"]])
        self.assertEqual(["final_result"], [p["name"] for p in worker["data"]["outputs"]])
        self.assertEqual("analyze_instruction", migrated["edges"][0]["targetHandle"])
        self.assertEqual("final_result", migrated["edges"][1]["sourceHandle"])

        backup = apply_migration(plan, self.root / "backups")
        self.assertTrue((backup / "child.json").exists())
        self.assertNotIn("interface", json.loads((backup / "child.json").read_text())["nodes"][0]["data"])
        self.assertEqual("analyze_instruction", json.loads(child_path.read_text())["nodes"][0]["data"]["interface"])

        graphs = {name: json.loads((self.root / f"{name}.json").read_text()) for name in ("child", "parent")}
        child_graph = graphs["child"]
        child_graph["nodes"].insert(1, {"id": "echo", "type": "transform", "data": {"endpoint": "/echo"}})
        child_graph["edges"] = [
            {"id": "ci", "source": "analyze_instruction", "sourceHandle": "value", "target": "echo", "targetHandle": "text"},
            {"id": "co", "source": "echo", "sourceHandle": "text", "target": "final_result", "targetHandle": "value"},
        ]
        app = Flask(__name__)
        app.add_url_rule("/echo", endpoint="echo", view_func=lambda: jsonify(outputs={"text": request.json["inputs"]["text"]}), methods=["POST"])
        app.add_url_rule("/api/dags/<dag_id>", endpoint="get_child", view_func=lambda dag_id: jsonify(child_graph), methods=["GET"])
        payload, status = execute_graph(graphs["parent"], app.test_client())
        self.assertEqual(200, status)
        self.assertEqual("", payload["graphOutputs"]["result"])

    def test_duplicate_public_ids_are_conflicts_and_not_applied(self):
        path = self.root / "duplicate.json"
        write(path, {
            "dagId": "duplicate", "nodes": [
                {"id": "first", "type": "input", "data": {"interface": "same", "label": "First"}},
                {"id": "second", "type": "input", "data": {"interface": "same", "label": "Second"}},
            ], "edges": [],
        })
        plan = plan_migration(self.root)
        self.assertTrue(any("duplicate public input interface ID 'same'" in item for item in plan.conflicts))
        with self.assertRaisesRegex(RuntimeError, "conflicts"):
            apply_migration(plan, self.root / "backups")

    def test_malformed_node_ids_are_reported_without_guessing(self):
        path = self.root / "bad.json"
        write(path, {"dagId": "bad", "nodes": [{"id": "Bad ID", "type": "output", "data": {"label": "Result"}}], "edges": []})
        plan = plan_migration(self.root)
        self.assertTrue(any("malformed ID 'Bad ID'" in item for item in plan.conflicts))


if __name__ == "__main__":
    unittest.main()
