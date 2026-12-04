"""Explore request formats without making any API calls."""
import json
from forbantearny.llm import prepare

PROMPT = "Judge whether 'Floorkna rie torreshstshie' resembles a pronounceable phrase."
SYSTEM = "Respond in one short sentence."
MODEL = "example/model"
FORMATS = ("chat-completions", "openai-responses", "anthropic-messages")
MAX_TOKENS = 100

if __name__ == "__main__":
    for wire in FORMATS:
        _, endpoint, payload = prepare(PROMPT, system=SYSTEM, model=MODEL,
                                       wire_format=wire, max_tokens=MAX_TOKENS)
        print(endpoint)
        print(json.dumps(payload, indent=2, ensure_ascii=False))
