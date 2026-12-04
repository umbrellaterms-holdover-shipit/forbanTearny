import os
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from flask import Flask

from flowtext.dags.executor import execute_graph
from flowtext.web.routes import register_routes
from flowtext.web.transforms import register_transforms
from flowtext.workspace import (
    WorkspaceError,
    apply_workspace_patch,
    find_workspace,
    list_workspace,
    read_workspace,
    workspace_revision,
    write_workspace,
)


class WorkspaceTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.root = Path(self.temp.name)
        experiments = self.root / "experiments"
        experiments.mkdir()
        (self.root / "objective.md").write_text("Find useful predictions.\n", encoding="utf-8")
        (experiments / "e003.md").write_text("NOT A PREDICSHUN\n", encoding="utf-8")
        (experiments / "e001.md").write_text("first\nPREDICTION: alpha\nthird\n", encoding="utf-8")
        (experiments / "e002.md").write_text("PREDICTION: beta\nPREDICTION: gamma\n", encoding="utf-8")

    def tearDown(self):
        self.temp.cleanup()

    def test_acceptance_sequence_and_deterministic_order(self):
        self.assertEqual(
            "experiments/e001.md\nexperiments/e002.md\nexperiments/e003.md",
            list_workspace("experiments/", root=self.root),
        )
        found = find_workspace("PREDICTION:", "experiments/*.md", root=self.root)
        self.assertEqual([
            "experiments/e001.md:2:1:PREDICTION: alpha",
            "experiments/e002.md:1:1:PREDICTION: beta",
            "experiments/e002.md:2:1:PREDICTION: gamma",
        ], found.splitlines())
        self.assertEqual("", find_workspace("PREDICTIONS:", "experiments/*.md", root=self.root))
        excerpt = read_workspace("experiments/e001.md", "2", "3", root=self.root)
        self.assertEqual("FILE experiments/e001.md\n2 | PREDICTION: alpha\n3 | third", excerpt)
        write_workspace("results/selected.txt", "CREATE", excerpt, root=self.root)
        self.assertEqual("FILE results/selected.txt\n1 | FILE experiments/e001.md\n2 | 2 | PREDICTION: alpha\n3 | 3 | third", read_workspace("results/selected.txt", root=self.root))

    def test_write_modes_fail_loudly(self):
        write_workspace("new.txt", "CREATE", "one\n", root=self.root)
        with self.assertRaisesRegex(WorkspaceError, "refuses to overwrite"):
            write_workspace("new.txt", "CREATE", "two\n", root=self.root)
        with self.assertRaisesRegex(WorkspaceError, "requires an existing"):
            write_workspace("missing.txt", "REPLACE", "two\n", root=self.root)
        with self.assertRaisesRegex(WorkspaceError, "requires an existing"):
            write_workspace("missing.txt", "APPEND", "two\n", root=self.root)
        write_workspace("new.txt", "APPEND", "two\n", root=self.root)
        write_workspace("new.txt", "REPLACE", "done\n", root=self.root)
        self.assertEqual("done\n", (self.root / "new.txt").read_text(encoding="utf-8"))

    def test_unsafe_missing_binary_and_ranges(self):
        for unsafe in ("../outside", "../../x", "C:\\Windows\\x", "/etc/passwd"):
            with self.subTest(unsafe=unsafe), self.assertRaises(WorkspaceError):
                read_workspace(unsafe, root=self.root)
        with self.assertRaisesRegex(WorkspaceError, "does not exist"):
            read_workspace("missing.txt", root=self.root)
        with self.assertRaisesRegex(WorkspaceError, "invalid line range"):
            read_workspace("objective.md", "2", "9", root=self.root)
        (self.root / "binary.bin").write_bytes(b"hello\0world")
        with self.assertRaisesRegex(WorkspaceError, "binary"):
            read_workspace("binary.bin", root=self.root)

    def test_exact_revision_protected_atomic_patch(self):
        base = workspace_revision(root=self.root)
        patch_text = """--- experiments/e001.md
+++ experiments/e001.md
@@ -1,3 +1,3 @@
 first
-PREDICTION: alpha
+PREDICTION: revised
 third
"""
        revised = apply_workspace_patch(patch_text, base, root=self.root)
        self.assertNotEqual(base, revised)
        self.assertIn("PREDICTION: revised", (self.root / "experiments/e001.md").read_text(encoding="utf-8"))
        with self.assertRaisesRegex(WorkspaceError, "revision mismatch"):
            apply_workspace_patch(patch_text, base, root=self.root)

        before = (self.root / "experiments/e001.md").read_text(encoding="utf-8")
        bad_multi = """--- experiments/e001.md
+++ experiments/e001.md
@@ -1,1 +1,1 @@
-first
+changed
--- experiments/e002.md
+++ experiments/e002.md
@@ -1,1 +1,1 @@
-does not match
+changed
"""
        with self.assertRaisesRegex(WorkspaceError, "does not match"):
            apply_workspace_patch(bad_multi, revised, root=self.root)
        self.assertEqual(before, (self.root / "experiments/e001.md").read_text(encoding="utf-8"))

    def test_transform_and_host_patch_endpoints(self):
        app = Flask(__name__)
        register_routes(app); register_transforms(app)
        with patch("flowtext.workspace.WORKSPACE_ROOT", self.root):
            client = app.test_client()
            response = client.post("/transform/workspace-find", json={"inputs": {"query": "PREDICTION:", "path": "experiments/*.md"}})
            self.assertEqual(200, response.status_code)
            self.assertEqual(3, len(response.json["outputs"]["text"].splitlines()))
            state = client.get("/api/workspace").get_json()
            response = client.post("/api/workspace/patch", json={"base": state["revision"], "patch": """--- objective.md
+++ objective.md
@@ -1,1 +1,1 @@
-Find useful predictions.
+Find exact predictions.
"""})
            self.assertEqual(200, response.status_code)
            self.assertEqual("Find exact predictions.\n", (self.root / "objective.md").read_text(encoding="utf-8"))

    def test_flowtext_dag_acceptance(self):
        app = Flask(__name__)
        register_routes(app); register_transforms(app)
        def input_node(node_id, value):
            return {"id": node_id, "type": "input", "data": {"interface": node_id, "label": node_id, "field": "value", "value": value}}
        def transform_node(node_id, endpoint):
            return {"id": node_id, "type": "transform", "data": {"label": node_id, "endpoint": endpoint}}
        def output_node(node_id):
            return {"id": node_id, "type": "output", "data": {"interface": node_id, "label": node_id}}
        def edge(number, source, target, target_handle, source_handle="value"):
            return {"id": f"e{number}", "source": source, "target": target, "sourceHandle": source_handle, "targetHandle": target_handle, "data": {"text": ""}}
        graph = {"dagId": "workspace-acceptance", "nodes": [
            input_node("directory", "experiments/"), input_node("glob", "experiments/*.md"),
            input_node("query", "PREDICTION:"), input_node("read-path", "experiments/e001.md"),
            input_node("start", "2"), input_node("end", "3"), input_node("write-path", "results/from-dag.txt"),
            input_node("mode", "CREATE"), transform_node("list", "/transform/workspace-list"),
            transform_node("find", "/transform/workspace-find"), transform_node("read", "/transform/workspace-read"),
            transform_node("write", "/transform/workspace-write"), transform_node("read-new", "/transform/workspace-read"),
            output_node("listing"), output_node("matches"), output_node("new-file"),
        ], "edges": [
            edge(1, "directory", "list", "path"), edge(2, "list", "listing", "value", "text"),
            edge(3, "query", "find", "query"), edge(4, "glob", "find", "path"), edge(5, "find", "matches", "value", "text"),
            edge(6, "read-path", "read", "path"), edge(7, "start", "read", "start"), edge(8, "end", "read", "end"),
            edge(9, "write-path", "write", "path"), edge(10, "mode", "write", "mode"), edge(11, "read", "write", "content", "text"),
            edge(12, "write-path", "read-new", "path"), edge(13, "write", "read-new", "after", "text"),
            edge(14, "read-new", "new-file", "value", "text"),
        ]}
        with patch("flowtext.workspace.WORKSPACE_ROOT", self.root):
            payload, status = execute_graph(graph, app.test_client())
        self.assertEqual(200, status, payload)
        self.assertIn("experiments/e001.md", payload["graphOutputs"]["listing"])
        self.assertEqual(3, len(payload["graphOutputs"]["matches"].splitlines()))
        self.assertIn("PREDICTION: alpha", payload["graphOutputs"]["new-file"])


if __name__ == "__main__":
    unittest.main()
