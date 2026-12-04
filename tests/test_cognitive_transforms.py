import unittest
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from flask import Flask

from flowtext.web.transforms import register_transforms


class CognitiveTransformTests(unittest.TestCase):
    def setUp(self):
        self.app = Flask(__name__)
        register_transforms(self.app)
        self.client = self.app.test_client()
        self.temp = TemporaryDirectory()
        self.root = Path(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def post(self, endpoint, inputs):
        return self.client.post(endpoint, json={"inputs": inputs})

    def test_first_novel_selects_first_non_refractory_candidate(self):
        recent = "FILE memory.md\n1 | RECENT KEYS:\n2 | - same idea"
        same = "TYPE: QUESTION\nKEY: same idea\nCONTENT: repeated"
        different = "TYPE: QUESTION\nKEY: Different   Idea\nCONTENT: new"
        response = self.post("/transform/first-novel", {
            "candidate_a": same, "candidate_b": different, "candidate_c": "", "recent": recent,
        })
        self.assertEqual(200, response.status_code)
        self.assertEqual(different, response.json["outputs"]["value"])
        self.assertEqual("different idea", response.json["outputs"]["key"])
        self.assertIs(True, response.json["outputs"]["novel"])

    def test_first_novel_returns_deterministic_no_move(self):
        response = self.post("/transform/first-novel", {
            "candidate_a": "KEY: a", "candidate_b": "KEY: b", "candidate_c": "",
            "recent": "RECENT KEYS:\n- a\n- b",
        })
        self.assertEqual("refractory-exhausted", response.json["outputs"]["key"])
        self.assertIs(False, response.json["outputs"]["novel"])

    def test_rolling_memory_trims_and_moves_duplicate_to_newest(self):
        memory = "RECENT KEYS:\n- a\n- b\n- c"
        appended = self.post("/transform/rolling-memory", {"memory": memory, "item": "KEY: d", "limit": "3"})
        self.assertEqual("RECENT KEYS:\n- b\n- c\n- d", appended.json["outputs"]["text"])
        duplicate = self.post("/transform/rolling-memory", {"memory": memory, "item": "KEY: b", "limit": "3"})
        self.assertEqual("RECENT KEYS:\n- a\n- c\n- b", duplicate.json["outputs"]["text"])
        ignored = self.post("/transform/rolling-memory", {"memory": memory, "item": "KEY: refractory-exhausted", "limit": "3"})
        self.assertEqual(memory, ignored.json["outputs"]["text"])

    def test_rolling_memory_rejects_invalid_limits(self):
        for limit in ("no", "0", "51"):
            self.assertEqual(400, self.post("/transform/rolling-memory", {"memory": "", "item": "x", "limit": limit}).status_code)

    def test_workspace_sample_is_stable_and_seeded(self):
        (self.root / "archive").mkdir()
        (self.root / "archive" / "a.txt").write_text("a1\na2\na3\na4\na5\n", encoding="utf-8")
        (self.root / "archive" / "b.txt").write_text("b1\nb2\nb3\nb4\nb5\n", encoding="utf-8")
        with patch("flowtext.workspace.WORKSPACE_ROOT", self.root):
            first = self.post("/transform/workspace-sample", {"paths": "archive", "seed": "fixed", "lines": "2"})
            second = self.post("/transform/workspace-sample", {"paths": "archive", "seed": "fixed", "lines": "2"})
            variants = {
                self.post("/transform/workspace-sample", {"paths": "archive", "seed": str(seed), "lines": "2"}).json["outputs"]["text"]
                for seed in range(12)
            }
        self.assertEqual(first.json, second.json)
        self.assertTrue(first.json["outputs"]["text"].startswith("WEATHER SOURCE: archive/"))
        self.assertGreater(len(variants), 1)

    def test_workspace_sample_none_and_input_errors(self):
        with patch("flowtext.workspace.WORKSPACE_ROOT", self.root):
            self.assertEqual("NONE", self.post("/transform/workspace-sample", {"paths": "missing", "seed": "x", "lines": ""}).json["outputs"]["text"])
            self.assertEqual(400, self.post("/transform/workspace-sample", {"paths": "../bad", "seed": "x", "lines": "8"}).status_code)
            self.assertEqual(400, self.post("/transform/workspace-sample", {"paths": ".", "seed": "x", "lines": "41"}).status_code)

    def test_cognitive_search_weather_v2_uses_only_first_novel_key_for_queries(self):
        dag_path = Path(__file__).resolve().parents[1] / "assets/datasets/dags/cw7v2.json"
        dag = json.loads(dag_path.read_text(encoding="utf-8"))
        nodes = {node["id"]: node for node in dag["nodes"]}
        expected = {
            ("qa-first", "archive-a"), ("qa-first", "vault-a"),
            ("qb-first", "archive-b"), ("qb-first", "vault-b"),
        }
        query_edges = [
            edge for edge in dag["edges"]
            if edge.get("target") in {"archive-a", "vault-a", "archive-b", "vault-b"}
            and edge.get("targetHandle") == "query"
        ]
        self.assertEqual(expected, {(edge["source"], edge["target"]) for edge in query_edges})
        self.assertEqual(4, len(query_edges))
        self.assertTrue(all(edge.get("sourceHandle") == "key" for edge in query_edges))
        for node_id in ("qa-first", "qb-first"):
            self.assertIn("key", [port["name"] for port in nodes[node_id]["data"]["outputs"]])


if __name__ == "__main__":
    unittest.main()
