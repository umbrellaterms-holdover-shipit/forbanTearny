"""Compatibility interface for ApexDev's original OpenRouter client.

Transport and payload helpers now live in forbantearny.llm.openrouter.
ApexDev keeps its original file-backed credential policy and app title.
"""
from apexdev.config import resolve_api_key, secret_path
from forbantearny.llm.openrouter import (
    DEFAULT_BASE_URL, WIRE_FORMATS, OpenRouterConfig, OpenRouterError,
    OpenRouterClient as _SharedClient, build_messages, load_messages,
    split_instructions, messages_to_responses_input, resolve_wire_format,
    endpoint_for_wire_format, payload_for_wire_format, text_from_wire_response,
    run_nonstream_llm_request, chat_text_from_response, text_from_response_api,
    text_from_message_api, response_stream_delta_text, message_stream_delta_text,
    recommended_wire_format_for_model, recommended_api_for_model, stream_delta_text,
)

DEFAULT_APP_TITLE = "apex-dev"


def default_api_key_file():
    return secret_path("openrouter")


class OpenRouterClient(_SharedClient):
    def __init__(self, api_key=None, *, api_key_file=None, base_url=DEFAULT_BASE_URL,
                 http_referer=None, title=DEFAULT_APP_TITLE, timeout_s=120.0):
        self.config = OpenRouterConfig(
            api_key=resolve_api_key(explicit_key=api_key, provider="openrouter", path=api_key_file),
            base_url=base_url.rstrip("/"), http_referer=http_referer,
            title=title, timeout_s=timeout_s,
        )

    def _headers(self, *, require_auth=True):
        if require_auth and not self.config.api_key:
            raise OpenRouterError(f"OpenRouter API key not found. Run `apex keys set openrouter --stdin` or write {default_api_key_file()}.")
        return super()._headers(require_auth=require_auth)
