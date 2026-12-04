# Shared LLM transport (Build 0005)

The original ApexDev standard-library transport now lives in `forbantearny.llm.openrouter`. ApexDev re-exports its public helpers and subclasses the shared client, preserving its original file-backed key lookup and title. Other legacy implementations are unchanged pending migration tests.

## Dry run (no key, no network)

```python
from forbantearny.llm import prepare
wire, endpoint, payload = prepare('Judge the grammatical form of Floorkna rie.',
    model='example/model', system='Give one short judgment.', max_tokens=100)
print(endpoint, payload)
```

Try `python scratch/demos/llm_wire_demo.py` with the project installed (or `$env:PYTHONPATH = "src"`). Change the prompt and formats at the top. Compare `/chat/completions`, `/responses`, and `/messages`; system instructions and token limits are represented differently. The demo never sends a request.

## Explicit live use

```python
from forbantearny.llm import complete
result = complete('Judge the grammatical form of Floorkna rie.',
    model='YOUR_MODEL_ID', max_tokens=100)
print(result['text'])
print(result['raw'].get('usage'))
```

This is an actual network call and may incur charges. You must supply a model ID. No automatic retries or implicit paid calls. `complete` returns `wire_format`, `endpoint`, `payload`, `text`, and `raw` (including provider usage when present). Default format is chat-completions; explicitly choose `wire_format='auto'` to use the legacy provider-name heuristic, or one of the other two formats. The heuristic does not guarantee a model supports that endpoint. Extra payload options are passed through; do not let untrusted input control them. Do not log request/response contents containing sensitive data.

`OpenRouterClient(root=..., api_key=..., api_key_file=..., timeout_s=120, base_url=...)` allows explicit configuration. New shared client key precedence: explicit key, explicitly named key file if supplied, otherwise OPENROUTER_API_KEY, then shared config.toml `[llm].key_file` (default openrouter.key). Relative files resolve against project root. ApexDev retains its own original secret lookup. Client supports model listing, generation metadata, raw responses and streaming iterators via the existing methods. No network on import or construction. Keys excluded from config repr; do not serialize credentials. Use only trusted HTTPS base URLs, or an intentionally trusted local test endpoint. No automatic retries, cost enforcement or comprehensive validation of provider responses; callers must handle errors and enforce their own budget. Live providers and Windows remain untested.
