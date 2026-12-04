from __future__ import annotations

import json
import urllib.error
import urllib.request
from email.utils import parsedate_to_datetime
from datetime import datetime, timezone

from ..models import Judgment
from .. import settings

SYSTEM_PROMPT = """Judge whether the substituted word works naturally in this exact sentence in ordinary contemporary English.

Return VALID only if the sentence is both grammatically well-formed and lexically natural with this word in this position. It should be a usage that a normal English speaker could plausibly encounter in ordinary prose without needing to invent a special interpretation.

Do not rescue the sentence by imagining an unusual metaphor, poetic usage, joke, nonce compound, technical jargon, fictional terminology, coercive category shift, or highly specific missing context.

A sentence is not VALID merely because you can figure out what it could mean.

If the substituted word makes the sentence awkward, forces an unusual reinterpretation, occupies the wrong lexical or grammatical role, or would make a normal reader stop and infer a special intended meaning, return INVALID.

Use UNCERTAIN only when ordinary contemporary English usage is genuinely borderline. Do not use UNCERTAIN merely because a contrived interpretation is possible.

Semantic absurdity is allowed when the word still fits its ordinary grammatical and lexical role. For example, an absurd claim can still be VALID. The question is whether this word naturally belongs in this sentence position, not whether the sentence is true or sensible.

Reply with exactly VALID, INVALID, or UNCERTAIN."""

class OracleHTTPError(RuntimeError):
    def __init__(self, status: int, detail: str, retry_after: float | None = None) -> None:
        super().__init__(f"oracle HTTP {status}: {detail}")
        self.status = status
        self.retry_after = retry_after


class DeepSeekOracle:
    name = "openrouter-deepseek"

    def __init__(self, api_key: str | None = None, model: str | None = None, timeout: float | None = None) -> None:
        self.api_key = api_key or settings.read_openrouter_key()
        self.model = model or settings.ORACLE_MODEL
        self.version = self.model
        self.timeout = timeout if timeout is not None else settings.ORACLE_TIMEOUT_SECONDS
        self.url = settings.OPENROUTER_BASE_URL.rstrip("/") + "/chat/completions"

    def judge(self, sentence: str) -> Judgment:
        body = json.dumps({
            "model": self.model,
            "temperature": 0,
            "max_tokens": 8,
            "messages": [{"role": "system", "content": SYSTEM_PROMPT}, {"role": "user", "content": sentence}],
        }).encode("utf-8")
        request = urllib.request.Request(self.url, data=body, method="POST", headers={
            "Authorization": f"Bearer {self.api_key}", "Content-Type": "application/json",
            "HTTP-Referer": "https://github.com/dumbmachine-learning", "X-Title": "Dumb Machine M0",
        })
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                payload = json.load(response)
        except urllib.error.HTTPError as error:
            detail = error.read().decode("utf-8", errors="replace")
            header = error.headers.get("Retry-After") if error.headers else None
            retry_after = None
            if header:
                try:
                    retry_after = float(header)
                except ValueError:
                    try:
                        retry_after = max(0.0, (parsedate_to_datetime(header) - datetime.now(timezone.utc)).total_seconds())
                    except (TypeError, ValueError):
                        pass
            raise OracleHTTPError(error.code, detail, retry_after) from error
        answer = payload["choices"][0]["message"]["content"].strip().upper().rstrip(".")
        try:
            return Judgment[answer]
        except KeyError:
            return Judgment.UNCERTAIN

