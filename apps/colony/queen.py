from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ANT = HERE/"ant1.py"

subprocess.run([sys.executable, ANT, 'ant-a'])
subprocess.run([sys.executable, ANT, 'ant-b'])