from __future__ import annotations

import pytest

from dumbmachine_learning.db import Database


@pytest.fixture
def db(tmp_path):
    database = Database(tmp_path / "test.db")
    database.migrate()
    yield database
    database.close()

