from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ANT = HERE/"ant1.py"
WORLD = HERE/"world"
WORLD = WORLD.resolve()

ants = []

for name in ['ant-a', 'ant-b', 'ant-c']:
    ant = subprocess.Popen(
        [
            sys.executable,
            str(ANT),
            name,
            str(WORLD)
        ],
        cwd=WORLD
    )
    ants.append(ant)

#Wait for all the ants to finish
for ant in ants:
    ant.wait()