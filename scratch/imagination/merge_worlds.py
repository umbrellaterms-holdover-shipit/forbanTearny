from forbantearny.config import resource_path
import csv
from pathlib import Path


folder = resource_path('data') / 'explored_worlds'
output = Path("worlds.csv")
files = sorted(p for p in folder.glob("*.csv") if p != output)
seen = set()
with output.open("w", newline="", encoding="utf-8") as target:
    writer = None
    for path in files:
        with path.open(newline="", encoding="utf-8-sig") as source:
            for row in csv.DictReader(source):
                if writer is None:
                    writer = csv.DictWriter(target, fieldnames=list(row))
                    writer.writeheader()
                if set(row) != set(writer.fieldnames):
                    raise ValueError(f"Different columns: {path}")
                key = tuple(row[name] for name in writer.fieldnames)
                if key not in seen:
                    seen.add(key)
                    writer.writerow(row)
print(f"Merged {len(files)} files into {output}: {len(seen)} worlds")
