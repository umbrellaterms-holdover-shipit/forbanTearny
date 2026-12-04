"""Name selection has no access to character descriptions or synthesis inputs."""
import json
import random
import re
import unicodedata
from pathlib import Path
from collections.abc import Iterable


def name_key(name: str) -> str:
    normalized = unicodedata.normalize("NFKC", name).casefold()
    return " ".join(re.sub(r"[^\w\s]", " ", normalized).split())


class NameLibrary:
    def __init__(self, path: str | Path):
        document = json.loads(Path(path).read_text(encoding="utf-8-sig"))
        if document.get("schema_version") != 1 or not document.get("groups"):
            raise ValueError("Name library must contain version 1 locale groups")
        self.groups = document["groups"]
        for group in self.groups.values():
            for field in ("first_names", "last_names"):
                if not group.get(field) or any(not isinstance(n, str) or not n.strip() for n in group[field]):
                    raise ValueError(f"Name library groups require nonempty {field}")
        self.random = random.SystemRandom()

    def choose(self, used: Iterable[str], locale: str | None = None) -> dict:
        if locale is not None and locale not in self.groups:
            raise ValueError("Unknown name locale")
        excluded = {name_key(n) for n in used}
        locales = list(self.groups)
        self.random.shuffle(locales)
        if locale:
            locales.remove(locale)
            locales.insert(0, locale)
        for key in locales:
            group = self.groups[key]
            # Fast when pools are mostly unused; bounded to handle exhaustion.
            for _ in range(32):
                name = f"{self.random.choice(group['first_names'])} {self.random.choice(group['last_names'])}"
                if name_key(name) not in excluded:
                    return {"name": name, "locale": key}
            available = [f"{first} {last}" for first in group["first_names"] for last in group["last_names"] if name_key(f"{first} {last}") not in excluded]
            if available:
                return {"name": self.random.choice(available), "locale": key}
        raise ValueError("All names in the library are in use; edit a name manually or expand the name pools")
