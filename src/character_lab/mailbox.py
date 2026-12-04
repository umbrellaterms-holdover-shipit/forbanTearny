import io
import json
from pathlib import Path
from .storage import google_service


class LocalMailbox:
    def __init__(self, directory: str):
        self.path = Path(directory)
        self.path.mkdir(parents=True, exist_ok=True)

    def send(self, payload: dict) -> str:
        path = self.path / f"{payload['request_id']}.request.json"
        path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        return str(path)

    def receive(self, request_id: str) -> dict | None:
        path = self.path / f"{request_id}.response.json"
        return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None


class DriveMailbox:
    def __init__(self, folder: str):
        if not folder:
            raise ValueError("GOOGLE_DRIVE_FOLDER_ID is required")
        self.folder = folder
        self.api = google_service("drive", "v3")

    def send(self, payload: dict) -> str:
        from googleapiclient.http import MediaIoBaseUpload
        media = MediaIoBaseUpload(io.BytesIO(json.dumps(payload).encode()), mimetype="application/json")
        file = self.api.files().create(body={"name": f"{payload['request_id']}.request.json", "parents": [self.folder]}, media_body=media, fields="id", supportsAllDrives=True).execute()
        return f"https://drive.google.com/file/d/{file['id']}/view"

    def receive(self, request_id: str) -> dict | None:
        name = f"{request_id}.response.json"
        files = self.api.files().list(q=f"'{self.folder}' in parents and name = '{name}' and trashed = false", fields="files(id)", supportsAllDrives=True, includeItemsFromAllDrives=True).execute()["files"]
        if len(files) > 1:
            raise ValueError("Multiple response files found; retain exactly one")
        return json.loads(self.api.files().get_media(fileId=files[0]["id"], supportsAllDrives=True).execute()) if files else None
