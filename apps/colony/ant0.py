import sys
from pathlib import Path


environment = Path("C:/Users/Admin/code/forgeAlka/apps/colony/environment")
trail = environment/Path("food.txt")
name = sys.argv[1]

if trail.exists():
    print(f"{name}: I found the trail. So I'm following it")
else:
    print(f"{name}: There is no trail, so I'm leaving one.")
    trail.write_text(f"{name} was here.\n")

