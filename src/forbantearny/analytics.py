"""Lexical, role and output metrics; payload scores are heuristics, not semantic measurements."""
from __future__ import annotations
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path
from .conversations import Conversation, Message
from .language import index_tokens

def type_token_ratio(text: str) -> float:
    ts = index_tokens(text)
    return len(set(ts)) / len(ts) if ts else 0.0

def moving_ttr(texts: list[str], window: int = 5) -> list[float]:
    vals = []
    for i in range(len(texts)):
        vals.append(type_token_ratio("\n".join(texts[max(0, i-window+1):i+1])))
    return vals

def top_terms(text: str, n: int = 20, stopwords: set[str] | None = None) -> list[tuple[str, int]]:
    stopwords = stopwords or {"the", "a", "an", "and", "or", "to", "of", "in", "it", "is", "that", "this"}
    return Counter(t for t in index_tokens(text) if t not in stopwords and len(t) > 2).most_common(n)

def role_counts(conversations: list[Conversation]) -> dict[str, int]:
    return dict(Counter(m.role for conv in conversations for m in conv.messages))

def role_token_counts(conversations: list[Conversation]) -> dict[str, int]:
    c = Counter()
    for conv in conversations:
        for msg in conv.messages:
            c[msg.role] += msg.token_count()
    return dict(c)

def daily_role_tokens(conversations: list[Conversation]) -> dict[str, dict[str, int]]:
    out = defaultdict(Counter)
    for conv in conversations:
        for msg in conv.messages:
            day = str(int((msg.create_time or conv.create_time or 0) // 86400))
            out[day][msg.role] += msg.token_count()
    return {k: dict(v) for k, v in out.items()}

@dataclass(slots=True)
class TrendPoint:
    index: int
    user_tokens: int
    assistant_tokens: int
    rolling_user: float
    rolling_assistant: float

def rolling_average(values: list[int], window: int) -> list[float]:
    out = []
    for i in range(len(values)):
        chunk = values[max(0, i-window+1):i+1]
        out.append(sum(chunk) / len(chunk))
    return out

def conversation_output_trend(conv: Conversation, window: int = 7) -> list[TrendPoint]:
    user = [m.token_count() if m.role == "user" else 0 for m in conv.messages]
    assistant = [m.token_count() if m.role == "assistant" else 0 for m in conv.messages]
    ru, ra = rolling_average(user, window), rolling_average(assistant, window)
    return [TrendPoint(i, user[i], assistant[i], ru[i], ra[i]) for i in range(len(user))]

CONTENT_WEIGHTS = {"text": 1.0, "thoughts": 1.25, "reasoning_recap": 1.15, "multimodal_text": 1.35}

def message_payload(msg: Message) -> float:
    words = msg.token_count()
    unique = len(set(msg.content.lower().split()))
    density = unique / max(1, words)
    content_weight = CONTENT_WEIGHTS.get(msg.content_type, 1.0)
    structure_bonus = min(1.0, (msg.content.count(":") + msg.content.count("→") + msg.content.count('"')) / 20)
    return round((words * (0.5 + density) * content_weight) + structure_bonus, 4)

def conversation_payload(conv: Conversation) -> float:
    return round(sum(message_payload(m) for m in conv.messages), 4)

def corpus_payload(conversations: list[Conversation]) -> dict[str, float]:
    return {conv.id: conversation_payload(conv) for conv in conversations}

def write_trend_svg(values: list[float], out_path: str | Path, width: int = 640, height: int = 320) -> Path:
    out = Path(out_path)
    if not values:
        out.write_text("<svg xmlns='http://www.w3.org/2000/svg'></svg>", encoding="utf-8")
        return out
    maxv, minv = max(values), min(values)
    span = max(maxv - minv, 1e-9)
    pts = []
    for i, v in enumerate(values):
        x = 20 + (width - 40) * i / max(1, len(values) - 1)
        y = height - 20 - (height - 40) * (v - minv) / span
        pts.append(f"{x:.2f},{y:.2f}")
    svg = f"<svg xmlns='http://www.w3.org/2000/svg' width='{width}' height='{height}'><polyline fill='none' stroke='black' stroke-width='2' points='{' '.join(pts)}'/></svg>\n"
    out.write_text(svg, encoding="utf-8")
    return out
