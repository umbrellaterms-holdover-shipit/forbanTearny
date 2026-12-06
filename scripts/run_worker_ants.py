"""Run the current mechanical job board with the existing Python environment."""
from pathlib import Path
import sys
import json

ROOT = Path(__file__).resolve().parents[1]
WORKERS = 3

sys.path.insert(0, str(ROOT/"src"))
from forbantearny.worker_ants import run

if __name__ == "__main__":
    print(json.dumps(run(ROOT,WORKERS),indent=2))
