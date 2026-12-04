from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from typing import TypeVar

import httpx
from pydantic import BaseModel, ValidationError

from .models import ChildArticleBatch, ChildIdea, PagePlan

logger = logging.getLogger(__name__)
T = TypeVar("T", bound=BaseModel)


class GenerationError(RuntimeError):
    pass


@dataclass(frozen=True)
class OpenRouterClient:
    api_key: str
    model: str
    web_research: bool = True
    timeout_seconds: float = 120.0

    def _generate(self, *, prompt: str, schema_model: type[T], schema_name: str) -> T:
        if not self.api_key:
            raise GenerationError("OPENROUTER_API_KEY is not set")

        payload: dict = {
            "model": self.model,
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
            ],
            "response_format": {
                "type": "json_schema",
                "json_schema": {
                    "name": schema_name,
                    "strict": True,
                    "schema": schema_model.model_json_schema(),
                },
            },
            "provider": {"require_parameters": True},
        }
        if self.web_research:
            payload["tools"] = [{
                "type": "openrouter:web_search",
                "search_context_size": "low",
                "max_total_results": 5,
            }]

        logger.info("OpenRouter generation beginning model=%s schema=%s web=%s", self.model, schema_name, self.web_research)
        try:
            response = httpx.post(
                "https://openrouter.ai/api/v1/chat/completions",
                headers={"Authorization": f"Bearer {self.api_key}", "Content-Type": "application/json"},
                json=payload,
                timeout=self.timeout_seconds,
            )
            response.raise_for_status()
            result = response.json()
            usage = result.get("usage", {})
            logger.info(
                "OpenRouter generation complete prompt_tokens=%s completion_tokens=%s cost=%s",
                usage.get("prompt_tokens"), usage.get("completion_tokens"), usage.get("cost"),
            )
            content = result["choices"][0]["message"]["content"]
            if isinstance(content, list):
                content = "".join(part.get("text", "") for part in content if part.get("type") == "text")
            return schema_model.model_validate_json(content)
        except (httpx.HTTPError, KeyError, TypeError, json.JSONDecodeError, ValidationError) as exc:
            logger.exception("OpenRouter generation failed")
            raise GenerationError(str(exc)) from exc

    def plan_page(self, topic: str, child_count: int) -> PagePlan:
        return self._generate(
            prompt=f"""Write one compelling magazine-like article about this topic:\n\n{topic}\n\nReturn exactly {child_count} varied doors into further exploration. The article body must be plain text with short paragraphs, not Markdown headings. Avoid curriculum structure and generic labels. Child topics must be distinct, specific, and interesting. If web search is available, use it only when the topic benefits from current facts and weave sources into the prose as readable Markdown links.""",
            schema_model=PagePlan,
            schema_name="page_plan",
        )

    def write_children(self, children: list[ChildIdea]) -> ChildArticleBatch:
        compact = [child.model_dump() for child in children]
        batch = self._generate(
            prompt=f"""Write the full article body for every proposed child below. Return one article per topic, in the same order, preserving each topic string exactly. Each body should be substantive plain text with short paragraphs and no headings. Do not generate grandchildren.\n\n{json.dumps(compact, ensure_ascii=False)}""",
            schema_model=ChildArticleBatch,
            schema_name="child_article_batch",
        )
        if len(batch.articles) != len(children):
            raise GenerationError("model returned the wrong number of child articles")
        for expected, actual in zip(children, batch.articles, strict=True):
            if expected.topic != actual.topic:
                raise GenerationError("model changed or reordered child topics")
        return batch


SYSTEM_PROMPT = """You write an endlessly browsable, eccentric but trustworthy web magazine. Be conversational, concrete, curious, and willing to examine failures, disagreements, history, odd connections, and unresolved questions. Never write a course outline. Never mention being an AI or the generation process. Do not fabricate sources or URLs."""

