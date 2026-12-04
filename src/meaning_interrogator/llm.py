import importlib.util
import json
import os
from pathlib import Path
from openai import OpenAI, APIError

class LLMError(RuntimeError):
    pass

def load_settings(path=None):
    path = Path(path or Path.cwd() / "settings.py").resolve()
    if not path.is_file():
        raise LLMError(f"Settings file not found: {path}. Run from the project directory or use --settings.")
    spec = importlib.util.spec_from_file_location("interrogator_local_settings", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module, path.parent

class OpenRouterClient:
    def __init__(self, settings, directory):
        key = os.getenv("OPENROUTER_API_KEY", "").strip()
        if not key:
            key_path = directory / settings.OPENROUTER_KEY_FILE
            if key_path.is_file():
                key = key_path.read_text(encoding="utf-8-sig").strip()
        if not key:
            raise LLMError("Put your OpenRouter API key in openrouter.key or set OPENROUTER_API_KEY.")
        self.model = os.getenv("OPENROUTER_MODEL") or settings.OPENROUTER_MODEL
        self.attempts = settings.LLM_ATTEMPTS
        if self.attempts < 1:
            raise LLMError("LLM_ATTEMPTS must be positive")
        self.client = OpenAI(api_key=key, base_url=os.getenv("OPENROUTER_BASE_URL") or settings.OPENROUTER_BASE_URL,
                             timeout=settings.LLM_TIMEOUT_SECONDS, max_retries=0)

    def complete(self, instructions, payload):
        try:
            response = self.client.chat.completions.create(
                model=self.model,
                messages=[{"role": "system", "content": instructions},
                          {"role": "user", "content": json.dumps(payload, ensure_ascii=False)}],
                response_format={"type": "json_object"},
            )
            return response.choices[0].message.content or ""
        except (APIError, IndexError) as exc:
            raise LLMError(f"OpenRouter request failed ({type(exc).__name__}). Check connectivity, credentials, and model availability.") from exc

def structured(client, instructions, payload, validate):
    error = ""
    for _ in range(getattr(client, "attempts", 3)):
        raw = client.complete(instructions + (f"\nPrevious response was invalid: {error}. Return a complete corrected JSON object." if error else ""), payload)
        try:
            return validate(json.loads(raw))
        except (ValueError, TypeError, KeyError) as exc:
            error = str(exc)
    raise LLMError(f"Invalid LLM response after bounded retries: {error}")
