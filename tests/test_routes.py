from unittest.mock import patch

from wander import db


def test_index(client):
    response = client.get("/")
    assert response.status_code == 200
    assert b"What do you want to wander into?" in response.data


def test_start_redirects_to_generated_root(client):
    with patch("wander.routes.generator.create_root", return_value=42) as create_root:
        response = client.post("/start", data={"topic": "building AI agents"})
    assert response.status_code == 302
    assert response.headers["Location"].endswith("/pages/42")
    create_root.assert_called_once_with("building AI agents")


def test_page_records_visit_and_renders_existing_children(app, client):
    with app.app_context():
        root = db.create_page(parent_id=None, slug="root", title="Root title", teaser="A useful teaser here", body="Root body", topic="root")
        db.create_page(parent_id=root, slug="child", title="An enticing child", teaser="A sufficiently detailed child teaser", body="Child body", topic="child")
        db.get_db().commit()
    response = client.get(f"/pages/{root}?from=999")
    assert response.status_code == 200
    assert b"An enticing child" in response.data
    with app.app_context():
        visit = db.get_db().execute("SELECT * FROM visits WHERE page_id = ?", (root,)).fetchone()
        assert visit is not None
        assert visit["referrer_page_id"] is None
