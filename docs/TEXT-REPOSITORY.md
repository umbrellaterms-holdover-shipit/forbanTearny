# Shared playground text repository

Open Corpus Playground in IDEA, Connect, then Add folder / file. Choose the folders containing your material (Documents, vaults, conversation archives, code). Scans run in a cancellable local worker thread and commit one source at a time. Unchanged files are skipped on rescan; changed files replace their old passages. Search uses SQLite FTS5 BM25, literal terms joined with AND and quoted phrases. Select a passage to see its indexed text and source. Forget source deletes indexed copies, never originals. Missing files are not automatically purged; forget the root and rescan when needed.

Supported initial formats: UTF-8/UTF-16 BOM plain text, Markdown, common source/data text formats, DOCX text and the canonical messages.jsonl ZIP format used by scratch/language/corpusinator.py (user/assistant only). ZIP is not generic archive extraction. PDF, 7z, OCR, legacy Word and semantic search are not implemented. Source file limit 256 MiB; DOCX XML 32 MiB; ZIP member 256 MiB. Hidden/system/dependency/obvious secret paths are skipped heuristically, not a guarantee of secret detection. Choose only folders you intend to index. No symlinks or junction traversal. No original file edits.

Default database: %LOCALAPPDATA%/forbanTearny/text-repository.sqlite3 on Windows, XDG_DATA_HOME or ~/.local/share elsewhere. Override with FORBANTEARNY_TEXT_REPOSITORY. It is outside the repository by default and contains local copies of text; not encrypted by this application. No networking or downloads. SQLite WAL supports concurrent readers while scanning.

Python API: forbantearny.text_repository.stats/search/passage/words/scan/forget. The playground registry exposes corpus-search, corpus-passage and corpus-words to every instrument, not just Corpus Playground. For example, Keflex Embedding Lab > Words from your corpus samples vocabulary from matching passages or the entire repository. The original Corpusinator grammar/POS pipeline remains unchanged; it can consume repository passages in future.

Initial validation: focused regression tests authored in tests/test_text_repository.py. No actual laptop files accessed by this implementation work.
