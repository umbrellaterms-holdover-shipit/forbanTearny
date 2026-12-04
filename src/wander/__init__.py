from __future__ import annotations

import atexit
import logging
from concurrent.futures import ThreadPoolExecutor

from flask import Flask
from forbantearny.config import project_root

from . import db
from .config import Config


def create_app(test_config: dict | None = None) -> Flask:
    application = project_root() / "apps/wander"
    app = Flask(__name__, instance_relative_config=True,
                template_folder=str(application / "templates"),
                static_folder=str(application / "static"))
    config = Config.from_env(app.instance_path)
    app.config.from_mapping(config.as_flask_config())
    if test_config:
        app.config.update(test_config)

    logging.basicConfig(
        level=logging.DEBUG if app.config["DEBUG"] else logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    app.logger.info("Starting with model=%s database=%s", app.config["OPENROUTER_MODEL"], app.config["DATABASE"])

    db.init_app(app)
    with app.app_context():
        db.init_db()

    executor = ThreadPoolExecutor(max_workers=app.config["GENERATION_WORKERS"], thread_name_prefix="generation")
    app.extensions["generation_executor"] = executor
    atexit.register(executor.shutdown, wait=False, cancel_futures=True)

    from .routes import bp

    app.register_blueprint(bp)
    return app

