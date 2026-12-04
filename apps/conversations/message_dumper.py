import yaml
from pathlib import Path

config_file = Path("./config/EMDRemember.yaml")
with config_file.open("r", encoding="utf-8") as f:
            config = yaml.safe_load(f)

messages = config['text']['messages']

lines = []
for message in messages:
    line = f'### {message}'
    lines.append(line)

output = '\n\n'.join(lines)

with open('messages.md', 'w') as f:
    f.write(output)