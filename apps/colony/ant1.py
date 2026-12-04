import sys
from pathlib import Path
import random
import time
import os

name = sys.argv[1]
world_root = Path(sys.argv[2]).resolve()

for _ in range(10):
    here = Path.cwd()
    location = here.relative_to(world_root)
    print(f"{name}: {location if str(location) != '.' else '/'}", flush=True)

    # Places immediately below me
    moves = [p for p in here.iterdir() if p.is_dir()]

    # I can also go back te way I came
    if here != world_root:
        moves.append(here.parent)

    if not moves:
        print(f"{name}: nowhere to go", flush=True)
        time.sleep(0.5)
        continue

    destination = random.choice(moves)
    os.chdir(destination)

    time.sleep(0.15)
