from __future__ import annotations

import logging
import re
import secrets

from flask import current_app

from . import db
from .llm import OpenRouterClient

logger = logging.getLogger(__name__)


def _client() -> OpenRouterClient:
    return OpenRouterClient(
        api_key=current_app.config["OPENROUTER_API_KEY"],
        model=current_app.config["OPENROUTER_MODEL"],
        web_research=current_app.config["WEB_RESEARCH"],
    )


def slugify(title: str) -> str:
    stem = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")[:70] or "page"
    return f"{stem}-{secrets.token_hex(4)}"


def create_root(topic: str) -> int:
    logger.info("Root generation beginning topic=%r", topic)
    plan = _client().plan_page(topic, current_app.config["CHILD_COUNT"])
    articles = _client().write_children(plan.children)
    connection = db.get_db()
    with connection:
        root_id = db.create_page(
            parent_id=None, slug=slugify(plan.title), title=plan.title,
            teaser=plan.teaser, body=plan.body, topic=topic,
        )
        for idea, article in zip(plan.children, articles.articles, strict=True):
            db.create_page(
                parent_id=root_id, slug=slugify(idea.title), title=idea.title,
                teaser=idea.teaser, body=article.body, topic=idea.topic,
            )
    logger.info("Root generation complete page_id=%s children=%s", root_id, len(plan.children))
    return root_id


def generate_children(page_id: int) -> None:
    if not db.claim_child_generation(page_id):
        return
    page = db.get_page(page_id)
    if page is None:
        return
    try:
        logger.info("Child generation beginning page_id=%s", page_id)
        plan = _client().plan_page(page["topic"], current_app.config["CHILD_COUNT"])
        articles = _client().write_children(plan.children)
        connection = db.get_db()
        with connection:
            for idea, article in zip(plan.children, articles.articles, strict=True):
                db.create_page(
                    parent_id=page_id, slug=slugify(idea.title), title=idea.title,
                    teaser=idea.teaser, body=article.body, topic=idea.topic,
                )
            db.set_generation_status(page_id, "ready")
        logger.info("Child generation complete page_id=%s children=%s", page_id, len(plan.children))
    except Exception:
        db.set_generation_status(page_id, "failed")
        logger.exception("Child generation failed page_id=%s", page_id)


def submit_child_generation(app, page_id: int) -> None:
    def task() -> None:
        with app.app_context():
            generate_children(page_id)

    app.extensions["generation_executor"].submit(task)

