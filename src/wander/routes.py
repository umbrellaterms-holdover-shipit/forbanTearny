from __future__ import annotations

from flask import Blueprint, abort, current_app, flash, redirect, render_template, request, url_for

from . import db, generator
from .llm import GenerationError

bp = Blueprint("site", __name__)


@bp.get("/")
def index():
    roots = db.get_db().execute("SELECT * FROM pages WHERE parent_id IS NULL ORDER BY id DESC LIMIT 12").fetchall()
    return render_template("index.html", roots=roots)


@bp.post("/start")
def start():
    topic = request.form.get("topic", "").strip()
    if len(topic) < 3:
        flash("Give the rabbit hole a little more to work with.", "error")
        return redirect(url_for("site.index"))
    try:
        page_id = generator.create_root(topic)
    except GenerationError as exc:
        current_app.logger.error("Root generation failed: %s", exc)
        flash("The world failed to generate. Check the server log and try again.", "error")
        return redirect(url_for("site.index"))
    return redirect(url_for("site.page", page_id=page_id))


@bp.get("/pages/<int:page_id>")
def page(page_id: int):
    page_row = db.get_page(page_id)
    if page_row is None:
        abort(404)
    referrer = request.args.get("from", type=int)
    db.record_visit(page_id, referrer)
    children = db.get_children(page_id)
    parent = db.get_page(page_row["parent_id"]) if page_row["parent_id"] else None
    if not children:
        generator.submit_child_generation(current_app._get_current_object(), page_id)
    current_app.logger.info("Page visit page_id=%s referrer=%s", page_id, referrer)
    return render_template("page.html", page=page_row, children=children, parent=parent)


@bp.post("/pages/<int:page_id>/retry")
def retry(page_id: int):
    if db.get_page(page_id) is None:
        abort(404)
    generator.submit_child_generation(current_app._get_current_object(), page_id)
    return redirect(url_for("site.page", page_id=page_id))

