from __future__ import annotations

import os

from flask import Flask

from flowtext.config import FRONTEND_DIST_DIR
from flowtext.web.routes import register_routes
from flowtext.web.transforms import register_transforms


def create_app(config: dict | None = None) -> Flask:
    """Build a configured FlowText Flask application."""
    app = Flask(__name__, static_folder=str(FRONTEND_DIST_DIR), static_url_path="")
    if config:
        app.config.update(config)
    register_routes(app)
    register_transforms(app)
    return app


app = create_app()


def main() -> None:
    app.run(debug=True, port=int(os.environ.get("PORT", "5000")))


if __name__ == "__main__":
    main()
