import pytest

from wander import create_app


@pytest.fixture
def app(tmp_path):
    app = create_app({
        "TESTING": True,
        "DATABASE": str(tmp_path / "test.sqlite3"),
        "OPENROUTER_API_KEY": "test-key",
        "CHILD_COUNT": 2,
    })
    yield app
    app.extensions["generation_executor"].shutdown(wait=True, cancel_futures=True)


@pytest.fixture
def client(app):
    return app.test_client()

