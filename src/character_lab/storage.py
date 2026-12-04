"""Small explicit table repositories. All values remain inspectable JSON."""
import json
from pathlib import Path
from typing import Protocol

TABLES = ("characters", "questions", "answers", "lineage", "reflections", "equivalences", "interrogations", "requests")


class Repository(Protocol):
    def read(self, table: str) -> list[dict]: ...
    def write(self, table: str, rows: list[dict]) -> None: ...


class JsonRepository:
    def __init__(self, directory: str):
        self.directory = Path(directory)
        self.directory.mkdir(parents=True, exist_ok=True)

    def read(self, table: str) -> list[dict]:
        path = self.directory / f"{table}.json"
        return json.loads(path.read_text(encoding="utf-8")) if path.exists() else []

    def write(self, table: str, rows: list[dict]) -> None:
        path = self.directory / f"{table}.json"
        temporary = path.with_suffix(".tmp")
        temporary.write_text(json.dumps(rows, indent=2), encoding="utf-8")
        temporary.replace(path)


def google_service(api: str, version: str):
    try:
        import google.auth
        from googleapiclient.discovery import build
    except ImportError as exc:
        raise RuntimeError('Install Google adapters with: pip install -e ".[google]"') from exc
    credentials, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/spreadsheets", "https://www.googleapis.com/auth/drive"])
    return build(api, version, credentials=credentials)


class GoogleSheetsRepository:
    """One worksheet per table, explicit headers; nested values encoded as JSON."""
    def __init__(self, spreadsheet_id: str):
        if not spreadsheet_id:
            raise ValueError("GOOGLE_SPREADSHEET_ID is required")
        self.id = spreadsheet_id
        self.api = google_service("sheets", "v4").spreadsheets()
        existing = self.api.get(spreadsheetId=self.id).execute()
        names = {s["properties"]["title"] for s in existing["sheets"]}
        missing = [{"addSheet": {"properties": {"title": t}}} for t in TABLES if t not in names]
        if missing:
            self.api.batchUpdate(spreadsheetId=self.id, body={"requests": missing}).execute()

    def read(self, table: str) -> list[dict]:
        values = self.api.values().get(spreadsheetId=self.id, range=f"'{table}'!A:AZ").execute().get("values", [])
        if not values:
            return []
        return [{key: json.loads(value) for key, value in zip(values[0], row)} for row in values[1:]]

    def write(self, table: str, rows: list[dict]) -> None:
        keys = list(dict.fromkeys(k for row in rows for k in row))
        values = [keys] + [[json.dumps(row.get(k)) for k in keys] for row in rows] if keys else []
        self.api.values().clear(spreadsheetId=self.id, range=f"'{table}'!A:AZ", body={}).execute()
        if values:
            self.api.values().update(spreadsheetId=self.id, range=f"'{table}'!A1", valueInputOption="RAW", body={"values": values}).execute()
