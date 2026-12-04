"""Offline contract test; real Google authentication remains a setup step."""
from character_lab import storage


class Result:
    def __init__(self, value):
        self.value = value

    def execute(self):
        return self.value


class FakeSheets:
    def __init__(self):
        self.cells = []
        self.cleared = False

    def spreadsheets(self):
        return self

    def values(self):
        return self

    def get(self, **kwargs):
        if 'range' in kwargs:
            return Result({'values': self.cells})
        return Result({'sheets': [{'properties': {'title': t}} for t in storage.TABLES]})

    def clear(self, **kwargs):
        self.cells = []
        self.cleared = True
        return Result({})

    def update(self, **kwargs):
        assert kwargs['valueInputOption'] == 'RAW'
        self.cells = kwargs['body']['values']
        return Result({})


def test_sheets_preserves_types_and_clears_removed_rows(monkeypatch):
    fake = FakeSheets()
    monkeypatch.setattr(storage, 'google_service', lambda *_: fake)
    repo = storage.GoogleSheetsRepository('spreadsheet')
    rows = [{'id': 'one', 'revision': 2, 'proposals': [{'name': 'Emma'}], 'classification': None}, {'id': 'two', 'revision': 1}]
    repo.write('answers', rows)
    result = repo.read('answers')
    assert result[0] == rows[0]
    assert result[1]['revision'] == 1
    repo.write('answers', rows[:1])
    assert fake.cleared
    assert repo.read('answers') == rows[:1]
