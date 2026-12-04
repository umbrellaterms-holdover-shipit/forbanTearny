"""Shared OpenRouter transport; no network access on import or dry runs."""
from .openrouter import (
    OpenRouterClient, OpenRouterError, build_messages, payload_for_wire_format,
    run_nonstream_llm_request, text_from_wire_response,
)


def prepare(prompt, *, model, system=None, wire_format="chat-completions",
            temperature=None, max_tokens=None, extra=None):
    """Return wire format, endpoint and payload without credentials or network."""
    return payload_for_wire_format(model=model, messages=build_messages(prompt=prompt, system=system),
                                   wire_format=wire_format, temperature=temperature,
                                   max_tokens=max_tokens, extra=extra)


def complete(prompt, *, model, system=None, wire_format="chat-completions",
             temperature=None, max_tokens=None, extra=None, client=None, root=None):
    """Explicit live request; return text, request metadata and raw response.

    May incur provider charges. No implicit retries or default model.
    """
    if client is None:
        client = OpenRouterClient(root=root)
    return run_nonstream_llm_request(client=client, model=model,
                                      messages=build_messages(prompt=prompt, system=system),
                                      wire_format=wire_format, temperature=temperature,
                                      max_tokens=max_tokens, extra=extra)


__all__ = ["OpenRouterClient", "OpenRouterError", "prepare", "complete", "build_messages",
           "payload_for_wire_format", "run_nonstream_llm_request", "text_from_wire_response"]
