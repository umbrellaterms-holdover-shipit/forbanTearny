import unittest
from unittest.mock import Mock, patch

from flask import Flask
import requests

from flowtext.web.transforms import register_transforms


class LLMTransformTests(unittest.TestCase):
    def setUp(self):
        app = Flask(__name__)
        register_transforms(app)
        self.client = app.test_client()
        self.key = self.enterContext(patch("flowtext.web.transforms.KEY_FILE"))
        self.key.exists.return_value = True
        self.key.read_text.return_value = " test-key\n"
        self.post = self.enterContext(patch("flowtext.web.transforms.requests.post"))

    def replies(self, *texts):
        responses = []
        for text in texts:
            response = Mock()
            response.json.return_value = {"choices": [{"message": {"content": text}}]}
            responses.append(response)
        self.post.side_effect = responses

    def transform(self, route="llm-novel", **inputs):
        return self.client.post(
            "/transform/" + route,
            json={"inputs": {"model": "test-model", "prompt": "Choose {{ topic }}",
                             "topic": "a query", **inputs}},
        )

    def prompt(self, call):
        return self.post.call_args_list[call].kwargs["json"]["messages"][-1]["content"]

    def test_first_novel_value_is_unchanged(self):
        self.replies("  new query\n")
        result = self.transform(forbidden="old query", system="Help with {{ topic }}")
        self.assertEqual(result.status_code, 200)
        self.assertEqual(result.json, {"outputs": {"text": "  new query\n"}})
        self.post.assert_called_once_with(
            "https://openrouter.ai/api/v1/chat/completions",
            headers={"Authorization": "Bearer test-key", "Content-Type": "application/json"},
            json={"model": "test-model", "messages": [
                {"role": "system", "content": "Help with a query"},
                {"role": "user", "content": "Choose a query"},
            ]}, timeout=120,
        )

    def test_duplicate_then_novel(self):
        self.replies("control", "different")
        result = self.transform(forbidden="control", system="Help with {{ topic }}")
        self.assertEqual(result.json["outputs"]["text"], "different")
        self.assertEqual(self.post.call_count, 2)
        self.assertTrue(self.prompt(1).startswith("Choose a query\n\n"))
        self.assertIn("DO NOT SAY ANY OF THESE EXACT STRINGS:\ncontrol", self.prompt(1))
        self.assertTrue(self.prompt(1).endswith("Output only the answer and nothing else."))
        self.assertEqual(self.post.call_args_list[1].kwargs["json"]["messages"][0],
                         {"role": "system", "content": "Help with a query"})

    def test_whitespace_is_stripped_only_for_comparison(self):
        self.replies(" \tcontrol\n", " novel \n")
        result = self.transform(forbidden="\n  control \r\n\t\n")
        self.assertEqual(result.json["outputs"]["text"], " novel \n")
        self.assertEqual(self.post.call_count, 2)

    def test_forbidden_is_rendered_from_other_inputs_for_duplicate_detection(self):
        self.replies("Morgan Vega - Chatlog.md", "new query")
        result = self.transform(
            forbidden="{{ seed }}\n{{ query_a }}\n{{ query_b }}",
            seed="control",
            query_a="The Vekta Hardware Platform Concept and Motivation.md",
            query_b="Morgan Vega - Chatlog.md",
        )
        self.assertEqual(result.json["outputs"]["text"], "new query")
        self.assertEqual(self.post.call_count, 2)
        self.assertIn(
            "DO NOT SAY ANY OF THESE EXACT STRINGS:\n"
            "Morgan Vega - Chatlog.md\n"
            "The Vekta Hardware Platform Concept and Motivation.md\n"
            "control\n",
            self.prompt(1),
        )

    def test_case_punctuation_and_internal_spaces_are_distinct(self):
        for candidate in ("Control", "control!", "con trol"):
            with self.subTest(candidate=candidate):
                self.post.reset_mock()
                self.replies(candidate)
                self.assertEqual(self.transform(forbidden="control").json["outputs"]["text"], candidate)
                self.post.assert_called_once()

    def test_rejected_candidates_remain_in_subsequent_forbidden_set(self):
        # A rejected candidate is already a member by definition; addition is
        # idempotent. Verify both rejected candidates remain in later prompts.
        self.replies(" control ", "other", "fresh")
        result = self.transform(forbidden="control\nother")
        self.assertEqual(result.json["outputs"]["text"], "fresh")
        self.assertEqual(self.post.call_count, 3)
        for call in (1, 2):
            self.assertIn("DO NOT SAY ANY OF THESE EXACT STRINGS:\ncontrol\nother\n", self.prompt(call))

    def test_duplicates_stop_after_four_attempts_and_return_final_raw_value(self):
        self.replies("control", " control", "control\n", " control \n")
        result = self.transform(forbidden="control")
        self.assertEqual(result.status_code, 200)
        self.assertEqual(result.json, {"outputs": {"text": " control \n"}})
        self.assertEqual(self.post.call_count, 4)

    def test_empty_forbidden_lines_and_missing_forbidden(self):
        for inputs in ({}, {"forbidden": "\n \t\n"}):
            with self.subTest(inputs=inputs):
                self.post.reset_mock()
                self.replies(" \n")
                self.assertEqual(self.transform(**inputs).json["outputs"]["text"], " \n")
                self.post.assert_called_once()

    def test_existing_llm_ignores_forbidden_and_preserves_output(self):
        self.replies(" control\n")
        result = self.transform(route="llm", forbidden="control")
        self.assertEqual(result.json, {"outputs": {"text": " control\n"}})
        self.post.assert_called_once()
        self.assertEqual(self.post.call_args.kwargs["json"]["messages"],
                         [{"role": "user", "content": "Choose a query"}])

    def test_validation_and_strict_jinja_for_both_routes(self):
        for route in ("llm", "llm-novel"):
            for inputs, status in (({"model": ""}, 400), ({"prompt": ""}, 400),
                                   ({"prompt": "{{ missing }}"}, 502),
                                   ({"system": "{{ missing }}"}, 502)):
                with self.subTest(route=route, inputs=inputs):
                    self.assertEqual(self.transform(route=route, **inputs).status_code, status)
            self.key.exists.return_value = False
            self.assertEqual(self.transform(route=route).status_code, 400)
            self.key.exists.return_value = True
        self.post.assert_not_called()

        result = self.transform(forbidden="{{ missing }}")
        self.assertEqual(result.status_code, 502)
        self.assertIn("missing", result.json["error"])
        self.post.assert_not_called()

    def test_provider_errors_are_not_retried(self):
        for route in ("llm", "llm-novel"):
            with self.subTest(route=route):
                self.post.reset_mock()
                response = Mock()
                response.raise_for_status.side_effect = requests.HTTPError("provider error")
                self.post.return_value = response
                result = self.transform(route=route)
                self.assertEqual(result.status_code, 502)
                self.assertEqual(result.json, {"error": "provider error"})
                self.post.assert_called_once()

    def test_forbidden_must_be_text(self):
        self.assertEqual(self.transform(forbidden=[]).status_code, 400)
        self.post.assert_not_called()


if __name__ == "__main__":
    unittest.main()
