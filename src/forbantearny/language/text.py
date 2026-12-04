"""Distinct legacy normalization policies for text and labels."""
from __future__ import annotations
import re
import unicodedata

# Citation patterns: e.g. 【123†L1-L2】
CITATION_RE = re.compile(r"【\d+†[A-Za-z0-9]+(-[A-Za-z0-9]+)?】")

def normalise_text(text: str,
                   remove_citations: bool = True,
                   squeeze_whitespace: bool = True) -> str:
    """Clean and normalise a message string.

    Parameters
    ----------
    text : str
        Raw message text.
    remove_citations : bool, optional
        Remove citation markers of the form ``【...】``.  Defaults to
        ``True``.
    squeeze_whitespace : bool, optional
        Collapse multiple consecutive whitespace characters into a
        single space.  Defaults to ``True``.

    Returns
    -------
    str
        The normalised text.
    """
    if not text:
        return ''
    out = "\n".join(split_lines(text))
    if remove_citations:
        out = CITATION_RE.sub('', out)
    if squeeze_whitespace:
        # Replace runs of whitespace with a single space
        out = re.sub(r"\s+", ' ', out)
    return out.strip()

def strip_markdown_fences(text: str) -> str:
    """Remove fenced code block markers from the text.

    Removes leading and trailing triple backtick fences and language
    specifiers.  Only the fence markers themselves are removed;
    indent is not adjusted.

    Parameters
    ----------
    text : str
        A text string that may include fenced code blocks.

    Returns
    -------
    str
        The text with fence markers removed.
    """
    pattern = re.compile(r"^\s*```.*?\n|```\s*$", re.DOTALL | re.MULTILINE)
    return pattern.sub('', text).strip()

def split_lines(text: str) -> list[str]:
    """Split text into lines normalising line endings.

    Parameters
    ----------
    text : str
        The input text.

    Returns
    -------
    list of str
        Lines of text with ``\r`` and ``\r\n`` converted to ``\n``.
    """
    return text.replace('\r\n', '\n').replace('\r', '\n').split('\n')

WHITESPACE_RE = re.compile(r"\s+")

def normalize_text(text: str) -> str:
    text = unicodedata.normalize("NFKC", text)
    text = "\n".join(WHITESPACE_RE.sub(" ", line).strip() for line in split_lines(text))
    return text.strip()

def normalize_title(title: str) -> str:
    return re.sub(r"[^\w .·-]+", "", normalize_text(title))[:120]

def normalize_role(role: str) -> str:
    role = (role or "unknown").lower().strip()
    aliases = {"assistant_tool": "tool", "model": "assistant", "human": "user"}
    return aliases.get(role, role)


def strip_frontmatter(markdown: str) -> str:
    return re.sub(r"^---\n.*?\n---\n", "", markdown, flags=re.S)

def markdown_word_count(markdown: str) -> int:
    body = strip_frontmatter(re.sub(r"`{3}.*?`{3}", "", markdown, flags=re.S))
    return len(re.findall(r"\b[\w']+\b", body))

def heading_outline(markdown: str) -> list[tuple[int, str]]:
    out = []
    for line in markdown.splitlines():
        m = re.match(r"^(#{1,6})\s+(.*)$", line)
        if m:
            out.append((len(m.group(1)), m.group(2).strip()))
    return out
