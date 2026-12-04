from wander import create_app, db


def test_pages_relationships_and_visits(app):
    with app.app_context():
        root = db.create_page(parent_id=None, slug="root", title="Root", teaser="A sufficiently long teaser", body="Body", topic="Topic")
        child = db.create_page(parent_id=root, slug="child", title="Child", teaser="Another long teaser", body="Body", topic="Child topic")
        db.get_db().commit()
        assert db.get_page(root)["title"] == "Root"
        assert [row["id"] for row in db.get_children(root)] == [child]
        db.record_visit(child, root)
        visit = db.get_db().execute("SELECT * FROM visits").fetchone()
        assert visit["page_id"] == child
        assert visit["referrer_page_id"] == root


def test_database_initialization_is_idempotent(app):
    with app.app_context():
        db.init_db()
        db.init_db()
        tables = {row[0] for row in db.get_db().execute("SELECT name FROM sqlite_master WHERE type='table'")}
        assert {"pages", "visits"} <= tables


def test_generated_page_survives_application_restart(tmp_path):
    database_path = tmp_path / "persistent.sqlite3"
    first_app = create_app({"TESTING": True, "DATABASE": str(database_path)})
    with first_app.app_context():
        page_id = db.create_page(
            parent_id=None,
            slug="bookmark-me",
            title="A page worth returning to",
            teaser="This page must remain exactly where it was left.",
            body="The stored article body, unchanged across application restarts.",
            topic="persistence",
        )
        db.get_db().commit()
    first_app.extensions["generation_executor"].shutdown(wait=True, cancel_futures=True)

    second_app = create_app({"TESTING": True, "DATABASE": str(database_path)})
    with second_app.app_context():
        restored = db.get_page(page_id)
        assert restored is not None
        assert restored["slug"] == "bookmark-me"
        assert restored["body"] == "The stored article body, unchanged across application restarts."
    second_app.extensions["generation_executor"].shutdown(wait=True, cancel_futures=True)
