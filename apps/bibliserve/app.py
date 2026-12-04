from pathlib import Path
from flask import Flask, request, redirect, url_for
from jinja2 import Environment, FileSystemLoader

app = Flask(__name__)

TEMPLATES_DIR = Path(__file__).parent / "templates"
jinja_env = Environment(loader=FileSystemLoader(TEMPLATES_DIR))

# Inject Flask's url_for into the standalone Jinja environment
jinja_env.globals["url_for"] = url_for

# Storage list for text entries
entries = [
    {"heading": "First Entry", "text": "This layout automatically stretches to fit any volume of text."},
    {"heading": None, "text": "Another block without a heading to show flexible rendering."}
]

@app.route("/", methods=["GET"])
def home():
    template = jinja_env.get_template("first.jinja")
    return template.render(
        page_title="Stream Reader", 
        entries=entries
    )

@app.route("/submit", methods=["POST"])
def submit():
    content = request.form.get("content")
    if content:
        entries.append({"heading": None, "text": content})
    return redirect(url_for("home"))

if __name__ == "__main__":
    app.run(host="127.0.0.1", port=5000, debug=True)