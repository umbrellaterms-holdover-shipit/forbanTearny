"""Load and transform conversation records independently of applications."""
from __future__ import annotations

import hashlib
import json
import re
from dataclasses import asdict, dataclass, field, replace
from pathlib import Path
from typing import Any, Iterable

from .search import SearchDocument
from .language.text import normalize_text, normalize_title, normalize_role
from .code_inspection import detect_code_signal


@dataclass(slots=True)
class Message:
    id: str
    role: str
    content: str
    parent_id: str | None = None
    create_time: float | None = None
    content_type: str = "text"
    conversation_id: str | None = None
    title: str | None = None
    source_file: str | None = None
    ordinal: int = 0
    metadata: dict[str, Any] = field(default_factory=dict)

    def token_count(self) -> int:
        return len(self.content.split())

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(slots=True)
class Conversation:
    id: str
    title: str = ""
    messages: list[Message] = field(default_factory=list)
    source_file: str | None = None
    create_time: float | None = None
    update_time: float | None = None
    metadata: dict[str, Any] = field(default_factory=dict)

    def iter_messages(self, roles: set[str] | None = None) -> Iterable[Message]:
        for msg in self.messages:
            if roles is None or msg.role in roles:
                yield msg

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def _extract_text(content: Any) -> tuple[str, str]:
    if isinstance(content, str):
        return content, "text"
    if isinstance(content, dict):
        ctype = content.get("content_type") or content.get("type") or "text"
        if isinstance(content.get("text"), str):
            return content["text"], ctype
        if isinstance(content.get("content"), str):
            return content["content"], ctype
        parts = content.get("parts")
        if isinstance(parts, list):
            out = []
            for part in parts:
                if isinstance(part, str):
                    out.append(part)
                elif isinstance(part, dict):
                    out.append(str(part.get("text") or part.get("content") or ""))
            return "\n".join(x for x in out if x), ctype
    return "", "text"


def load_conversations(path: str | Path, *, active_only: bool = False) -> list[Conversation]:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    if isinstance(data, dict) and "conversations" in data:
        data = data["conversations"]
    if isinstance(data, dict):
        data = [data]
    conversations = [_load_conversation(obj) for obj in data]
    return [filter_to_active_path(c) for c in conversations] if active_only else conversations


def _load_conversation(obj: dict[str, Any]) -> Conversation:
    cid = str(obj.get("conversation_id") or obj.get("id") or "conversation")
    conv = Conversation(
        id=cid,
        title=obj.get("title") or "",
        source_file=obj.get("source_file"),
        create_time=obj.get("create_time"),
        update_time=obj.get("update_time"),
        metadata={k: v for k, v in obj.items() if k not in {"messages", "mapping"}},
    )
    if isinstance(obj.get("messages"), list):
        for i, m in enumerate(obj["messages"]):
            raw = m.get("text") if "text" in m else m.get("content", "")
            text, ctype = _extract_text(raw)
            conv.messages.append(Message(
                id=str(m.get("node_id") or m.get("id") or m.get("message_id") or f"{cid}:{i}"),
                parent_id=m.get("parent") or m.get("parent_id"),
                role=str(m.get("role") or m.get("author", {}).get("role") or "unknown"),
                content=text,
                create_time=m.get("create_time"),
                content_type=str(m.get("content_type") or ctype),
                conversation_id=cid,
                title=conv.title,
                source_file=conv.source_file,
                ordinal=i,
                metadata={k: v for k, v in m.items() if k not in {"text", "content"}},
            ))
    elif isinstance(obj.get("mapping"), dict):
        nodes = list(obj["mapping"].values())
        nodes.sort(key=lambda n: ((n.get("message") or {}).get("create_time") is None, (n.get("message") or {}).get("create_time") or 0))
        for i, node in enumerate(nodes):
            msgobj = node.get("message")
            if not msgobj:
                continue
            author = msgobj.get("author") or {}
            text, ctype = _extract_text(msgobj.get("content", {}))
            if not text:
                continue
            conv.messages.append(Message(
                id=str(node.get("id") or msgobj.get("id") or f"{cid}:{i}"),
                parent_id=node.get("parent"),
                role=str(author.get("role") or "unknown"),
                content=text,
                create_time=msgobj.get("create_time"),
                content_type=ctype,
                conversation_id=cid,
                title=conv.title,
                source_file=conv.source_file,
                ordinal=i,
                metadata={"children": node.get("children", [])},
            ))
    return conv


def dump_conversations(conversations: list[Conversation], path: str | Path) -> None:
    Path(path).write_text(json.dumps([c.to_dict() for c in conversations], indent=2, ensure_ascii=False), encoding="utf-8")


@dataclass(slots=True)
class ActivePath:
    conversation_id: str
    title: str
    message_ids: list[str]

    def contains(self, message_id: str) -> bool:
        return message_id in self.message_ids


def infer_active_path(conversation: Conversation) -> ActivePath:
    """Infer an active path from parent pointers.

    If parent pointers are present, this follows the deepest leaf back to
    root. If not, it falls back to chronological message order.
    """
    if not conversation.messages:
        return ActivePath(conversation.id, conversation.title, [])

    by_id = {m.id: m for m in conversation.messages}
    children: dict[str, list[str]] = {m.id: [] for m in conversation.messages}
    for m in conversation.messages:
        if m.parent_id and m.parent_id in children:
            children[m.parent_id].append(m.id)

    if not any(children.values()):
        return ActivePath(conversation.id, conversation.title, [m.id for m in conversation.messages])

    depth_cache: dict[str, int] = {}

    def depth(mid: str) -> int:
        if mid in depth_cache:
            return depth_cache[mid]
        m = by_id[mid]
        if not m.parent_id or m.parent_id not in by_id:
            depth_cache[mid] = 0
        else:
            depth_cache[mid] = 1 + depth(m.parent_id)
        return depth_cache[mid]

    leaves = [m.id for m in conversation.messages if not children.get(m.id)]
    leaf = max(leaves, key=lambda mid: (depth(mid), by_id[mid].ordinal))
    path: list[str] = []
    current: str | None = leaf
    while current and current in by_id:
        path.append(current)
        current = by_id[current].parent_id
    path.reverse()
    return ActivePath(conversation.id, conversation.title, path)


def filter_to_active_path(conversation: Conversation) -> Conversation:
    path = infer_active_path(conversation)
    keep = set(path.message_ids)
    return replace(conversation, metadata=dict(conversation.metadata),
                   messages=[m for m in conversation.messages if m.id in keep])


@dataclass(slots=True)
class ConversationChunk:
    id: str
    conversation_id: str
    title: str
    start_ordinal: int
    end_ordinal: int
    messages: list[Message]

    def text(self) -> str:
        return "\n\n".join(f"{m.role}: {m.content}" for m in self.messages)


def split_by_tokens(conversation: Conversation, max_tokens: int = 1200, overlap_messages: int = 1) -> list[ConversationChunk]:
    if max_tokens <= 0:
        raise ValueError("max_tokens must be positive")
    chunks: list[ConversationChunk] = []
    current: list[Message] = []
    current_tokens = 0
    start = 0
    for msg in conversation.messages:
        t = msg.token_count()
        if current and current_tokens + t > max_tokens:
            end = current[-1].ordinal
            chunks.append(ConversationChunk(f"{conversation.id}:chunk:{len(chunks)}", conversation.id, conversation.title, start, end, list(current)))
            current = current[-overlap_messages:] if overlap_messages else []
            current_tokens = sum(m.token_count() for m in current)
            start = current[0].ordinal if current else msg.ordinal
        current.append(msg)
        current_tokens += t
    if current:
        chunks.append(ConversationChunk(f"{conversation.id}:chunk:{len(chunks)}", conversation.id, conversation.title, start, current[-1].ordinal, list(current)))
    return chunks


def split_many(conversations: list[Conversation], max_tokens: int = 1200) -> list[ConversationChunk]:
    out: list[ConversationChunk] = []
    for conv in conversations:
        out.extend(split_by_tokens(conv, max_tokens=max_tokens))
    return out


SENTENCE_RE = re.compile(r"(?<=[.!?])\s+(?=[A-Z0-9\"“])")


@dataclass(slots=True)
class SentenceRecord:
    sentence_id: str
    conversation_id: str
    message_id: str
    role: str
    ordinal: int
    sentence_index: int
    text: str


def split_message_sentences(text: str) -> list[str]:
    text = re.sub(r"\s+", " ", text.strip())
    if not text:
        return []
    return [s.strip() for s in SENTENCE_RE.split(text) if s.strip()]


def preprocess_sentences(conversations: list[Conversation]) -> list[SentenceRecord]:
    rows: list[SentenceRecord] = []
    for conv in conversations:
        for msg in conv.messages:
            for idx, sentence in enumerate(split_message_sentences(msg.content)):
                sid = f"{msg.id}:s{idx}"
                rows.append(SentenceRecord(sid, conv.id, msg.id, msg.role, msg.ordinal, idx, sentence))
    return rows


def to_tsv(rows: list[SentenceRecord]) -> str:
    lines = ["sentence_id\tconversation_id\tmessage_id\trole\tordinal\tsentence_index\ttext"]
    for r in rows:
        text = r.text.replace("\t", " ").replace("\n", " ")
        lines.append(f"{r.sentence_id}\t{r.conversation_id}\t{r.message_id}\t{r.role}\t{r.ordinal}\t{r.sentence_index}\t{text}")
    return "\n".join(lines) + "\n"


def conversation_documents(conversations: list[Conversation]) -> list[SearchDocument]:
    docs = []
    for conv in conversations:
        for msg in conv.messages:
            docs.append(SearchDocument(
                id=msg.id,
                text=msg.content,
                metadata={
                    "conversation_id": conv.id,
                    "title": conv.title,
                    "role": msg.role,
                    "ordinal": msg.ordinal,
                    "content_type": msg.content_type,
                },
            ))
    return docs


def chunk_documents(chunks) -> list[SearchDocument]:
    docs = []
    for chunk in chunks:
        docs.append(SearchDocument(
            id=chunk.id,
            text=chunk.text(),
            metadata={
                "conversation_id": chunk.conversation_id,
                "title": chunk.title,
                "start_ordinal": chunk.start_ordinal,
                "end_ordinal": chunk.end_ordinal,
            },
        ))
    return docs


def content_hash(text: str) -> str:
    """Hash the entire string, including isolated surrogate code points."""
    return hashlib.sha256(text.encode("utf-8", "surrogatepass")).hexdigest()


@dataclass(slots=True)
class DedupeResult:
    conversations: list[Conversation]
    dropped_message_ids: list[str]


def dedupe_messages(conversations: list[Conversation]) -> DedupeResult:
    """Remove repeated records within each conversation, not repeated speech.

    Compare all message fields except ordinal (the loader's row position).
    Keep conflicting records with the same ID and all distinct IDs. Never
    deduplicate across conversations or rewrite parent links.
    """
    dropped: list[str] = []
    out: list[Conversation] = []
    for conv in conversations:
        seen: dict[str, list[Message]] = {}
        clone = replace(conv, messages=[], metadata=dict(conv.metadata))
        for msg in conv.messages:
            candidates = seen.setdefault(msg.id, [])
            if any(msg == replace(prior, ordinal=msg.ordinal) for prior in candidates):
                dropped.append(msg.id)
                continue
            candidates.append(msg)
            clone.messages.append(msg)
        out.append(clone)
    return DedupeResult(out, dropped)


def preprocess_file(path: str | Path, *, dedupe: bool = False, normalize: bool = False) -> DedupeResult:
    """Load records; opt in to deduplication and/or lossy normalization.

    Deduplicate raw loaded records before normalization can make them equal.
    """
    conversations = load_conversations(path)
    result = dedupe_messages(conversations) if dedupe else DedupeResult(conversations, [])
    if normalize:
        for conv in result.conversations:
            conv.title = normalize_title(conv.title)
            for msg in conv.messages:
                msg.role = normalize_role(msg.role)
                msg.content = normalize_text(msg.content)
    return result


@dataclass(slots=True)
class CodeWindow:
    conversation_id: str
    center_message_id: str
    start_ordinal: int
    end_ordinal: int
    messages: list[Message]
    score: float


def extract_code_windows(conversations: list[Conversation], radius: int = 2, min_score: float = 5.0) -> list[CodeWindow]:
    windows: list[CodeWindow] = []
    for conv in conversations:
        for i, msg in enumerate(conv.messages):
            sig = detect_code_signal(msg.content, msg.content_type)
            if sig.score < min_score:
                continue
            start = max(0, i - radius)
            end = min(len(conv.messages), i + radius + 1)
            windows.append(CodeWindow(conv.id, msg.id, start, end - 1, conv.messages[start:end], sig.score))
    return windows


def message_to_markdown(message: Message) -> str:
    """Render the role and unchanged message content."""
    role = message.role.capitalize() if message.role else 'Message'
    return f"**{role}:**\n\n{message.content or ''}\n\n"


def conversation_to_markdown(conversation: Conversation) -> str:
    title = conversation.title or 'Conversation'
    return f"# {title}\n\n" + ''.join(map(message_to_markdown, conversation.messages))


def conversations_to_markdown(conversations: Iterable[Conversation]) -> str:
    return '\n\n'.join(map(conversation_to_markdown, conversations))


def conversations_to_workbook(conversations: Iterable[Conversation], output_path: str | Path) -> None:
    """Write one sheet per conversation using the generic workbook writer."""
    from .spreadsheets import write_workbook

    def rows(conversation):
        yield ['Index', 'Role', 'Content']
        for idx, msg in enumerate(conversation.messages):
            yield [idx, msg.role, msg.content]

    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    write_workbook(out, ((c.title or 'Conversation', rows(c)) for c in conversations))


def iter_export_messages(obj):
    """Normalize one native ChatGPT or Claude conversation's visible text.

    Yield (conversation ID, title, message ID, role, text). ChatGPT includes
    visible messages from all branches; Claude uses its chat_messages list.
    Never index system/tool records, hidden nodes, attachments or thinking blocks.
    """
    if not isinstance(obj, dict):
        raise ValueError("Expected a conversation object")
    if isinstance(obj.get("mapping"), dict):
        cid = str(obj.get("conversation_id") or obj.get("id") or "conversation")
        title = str(obj.get("title") or "Untitled")
        for node_id, node in obj["mapping"].items():
            if not isinstance(node, dict):
                continue
            msg = node.get("message")
            if not isinstance(msg, dict):
                continue
            role = (msg.get("author") or {}).get("role")
            metadata = msg.get("metadata") or {}
            if role not in ("user", "assistant") or metadata.get("is_visually_hidden_from_conversation"):
                continue
            if msg.get("recipient") not in (None, "all"):
                continue
            content = msg.get("content")
            if isinstance(content, dict):
                if content.get("content_type", "text") not in ("text", "multimodal_text"):
                    continue
                if isinstance(content.get("parts"), list):
                    content = {"parts": [p if isinstance(p, str) else p["text"]
                                         for p in content["parts"]
                                         if isinstance(p, str) or
                                         (isinstance(p, dict) and p.get("type", "text") == "text"
                                          and isinstance(p.get("text"), str))]}
            text, _ = _extract_text(content)
            if text.strip():
                yield cid, title, str(msg.get("id") or node_id), role, text
    elif isinstance(obj.get("chat_messages"), list):
        cid = str(obj.get("uuid") or obj.get("id") or "conversation")
        title = str(obj.get("name") or obj.get("title") or "Untitled")
        for i, msg in enumerate(obj["chat_messages"]):
            if not isinstance(msg, dict):
                continue
            role = {"human": "user", "user": "user", "assistant": "assistant"}.get(msg.get("sender"))
            if role is None:
                continue
            content = msg.get("content")
            if isinstance(content, list):
                blocks = [b["text"] for b in content if isinstance(b, dict)
                          and b.get("type") == "text" and isinstance(b.get("text"), str)]
                text = "\n".join(blocks) if blocks else ""
                # Some exports have a legacy text field and an empty content list.
                if not content and isinstance(msg.get("text"), str):
                    text = msg["text"]
            else:
                text, _ = _extract_text(msg.get("text") or content)
            if text.strip():
                yield cid, title, str(msg.get("uuid") or msg.get("id") or i), role, text
    else:
        raise ValueError("Unrecognized ChatGPT/Claude conversation record")
