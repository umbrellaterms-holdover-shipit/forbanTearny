# Capability catalogue

Current shared capabilities as of Build 0022. These are opt-in, independently usable functions. Existing experiment names are preserved; retired import paths are documented in CONSOLIDATION.md and history in CHANGELOG.md.

## Shared configuration and resources

```python
from forbantearny.config import project_root, load_config, resource_path, read_api_key
from forbantearny.resources import model_inventory

print(resource_path('models'))
for model in model_inventory():
    print(model['engine'], model['model'], model['available'])
```

- `project_root(root=None)`: explicit root, `FORBANTEARNY_ROOT`, nearest ancestor with config.toml or forbanTearny pyproject.toml, source checkout, then cwd.
- `load_config(root=None)`: reads config.toml as a dictionary; missing file returns an empty dictionary, invalid TOML raises.
- `resource_path(name, root=None, override=None)`: resolves `assets`, `models`, `data`, `runtime`, `ipc`, `workspace`, `cache`, or `secrets`; precedence is explicit override, `FORBANTEARNY_MODELS` (or corresponding uppercase resource name), config.toml, default. Relative paths resolve against the project root. No directories are created automatically.
- `read_api_key(root=None, explicit=None)`: explicit key, `OPENROUTER_API_KEY`, then configured key file. Never logs or stores the key. Do not put keys into a distributable archive.
- `model_inventory(root=None, models=None)`: checks expected nonempty model files and spaCy package availability without importing engines or connecting to a network. `available` is a presence check, not a guarantee of model completeness, authenticity, compatibility or inference success.

### Try it

From project root, with the package installed (or set `$env:PYTHONPATH = "src"` in PowerShell):

```powershell
python scratch/demos/check_local_models.py
```

Change `ROOT` or `MODELS` at the top of the script to inspect another model directory. A fresh source-only archive will show missing model weights; a populated model directory should show present entries. spaCy availability is checked against the running interpreter.

The bundled downloader is now in `scripts/` and writes to `apex-ignore/models/`. Local defaults now use `apex-ignore/models`, `apex-ignore/data`, `apex-ignore/runtime`, `apex-ignore/runtime/ipc`, `apex-ignore/data/workspace`, `apex-ignore/cache`, and `apex-ignore/secrets`. Run `python scripts/migrate_local_storage.py` after syncing. Legacy credentials, sync state and remaining hardcoded or custom paths are not automatically migrated.

For the current type-based resource layout and local recovery/migration instructions, see [RESOURCE_LAYOUT.md](RESOURCE_LAYOUT.md). Frontend source belongs in `apps/`, fixtures in `tests/fixtures/`.

## File IPC

```python
from forbantearny.ipc import FileChannel
channel = FileChannel('experiment')
channel.write(b'hello', timeout=1)
block = channel.read(timeout=1)
print(block.data)
block.ack()
```

Bounded byte transport with explicit acknowledgement, skip, save, timeouts and diagnostic inspection. No external service or third-party packages. See [IPC.md](IPC.md) for the filesystem protocol, approximate ordering, failure recovery, and the three-process demonstration (`python scratch/demos/file_ipc_demo.py`).

## Audio

```python
from forbantearny.audio import record, gain, play
play(*gain(*record(seconds=2), factor=0.5))
```

Normalized frame-major float32 arrays plus explicit Hz sample rate; PCM16 conversion, WAV file/byte roundtrips, gain, mono conversion, optional blocking record/play. No hardware initialization on import. See [AUDIO.md](AUDIO.md) for the data contract, configuration, limitations and `python scratch/demos/audio_ipc_demo.py` (offline audio + IPC demonstration).

## Speech

```python
from forbantearny.speech import speak, transcribe
text = transcribe(*speak('The little machine found a word.'))
```

Local English speech adapters: Faster-Whisper and Vosk recognition; Kokoro ONNX synthesis. Model paths and settings use shared configuration, backend loading is lazy and per-process cached. `forbantearny.audio.resample(samples, sample_rate, target_rate)` adds polyphase sample-rate conversion. See [SPEECH.md](SPEECH.md) and `python scratch/demos/speech_roundtrip.py`. Mocked backend tests only; real inference still requires local weights and runtime validation.

## LLM transport

```python
from forbantearny.llm import prepare, complete
wire, endpoint, payload = prepare('hello', model='example/model')
# Explicit live calls only: result = complete('hello', model='YOUR_MODEL_ID')
```

Standard-library OpenRouter transport moved from ApexDev; ApexDev compatibility adapter retains its credential policy. Dry-run request construction, three wire formats, normalized text/raw usage metadata, model listing and streaming. See [LLM.md](LLM.md) and `python scratch/demos/llm_wire_demo.py`. Live requests may cost money; none were made in this build.

## Language and search tokenization

```python
from forbantearny.language import search_tokens, index_tokens, corpus_tokens, analyze
print(corpus_tokens("Floorkna isn't dog-like."))
```

Distinct legacy tokenization policies, sentence splitting, rendering, shingles and lazy local English spaCy access (explicit tokenizer-only `blank:en` available). Dumb Machine tokenizer compatibility interfaces delegate to the shared code; the old ApexDev search/index tokenizer paths are retired. See [LANGUAGE.md](LANGUAGE.md) and `python scratch/language/tokenizer_comparison.py`. Full search/database integration is blocked by missing original non-Python assets.

## Invented word generation

```python
from forbantearny.language import seed_words, word_model, propose_word
seeds = seed_words('river ripple riddle rider ride')
model = word_model(seeds, [('ridder', True)], order=1)
print(propose_word(model, exclude=seeds))
```

Small character-transition model with accept/reject feedback, bounded novel candidate sampling, and caller-owned RNG. `python scratch/language/word_garden.py` combines the language library, shared runtime path and optional audio capture in an interactive experiment. See [WORD_GARDEN.md](WORD_GARDEN.md). This is a spelling-feedback model, not acoustic learning; recordings are collected locally for future experiments.

## Streaming capture and recognition

`record_chunks` provides continuous audio capture; `open_vosk`, `feed_vosk`, `finish_vosk` provide persistent local recognition. See [CONSOLIDATION.md](CONSOLIDATION.md) for the two-process recorder/listener and microphone sweep, retirement paths and validation.

## Tone synthesis and playback

`stereo_tone`, `loop_tone`, `pan_stereo`, `play_chunks` in `forbantearny.audio` replace duplicate callback machinery in the first two Gensound applications. All eleven remaining byte-identical ApexDev Gensound copies were retired. See [AUDIO.md](AUDIO.md) for the contract and migration limitations.

## Stereo sweep experiment

`apps/gensound/gensound3.py` demonstrates independent stereo pan sweeps with shared `stereo_tone`, `play_chunks`, `write_wav`. Both old recorder configurations are selectable in the script. Phase-period and excerpt operations remain local until another consumer needs them. See AUDIO.md.

## Layered tone mixing

`forbantearny.audio.mix_tones(frames, sample_rate, targets, previous=None)` returns `(stereo_samples, next_state)`. Targets map caller-owned oscillator IDs to `(frequency_hz, balance_0_to_1, amplitude_0_to_1)` tuples. State is returned explicitly; new oscillators ramp in, existing oscillators preserve phase and ramp amplitude/pan, removed oscillators ramp out for one block. Reuses stereo_tone; output is not normalized or clipped until playback/export. The scripted and JSON-driven Gensound 5/6 experiments use this function, `play_chunks` and `write_wav`. See AUDIO.md.

## Independent ranked search

`from forbantearny.search import SearchDocument, SearchIndex, build_search_index, parse_query`.
Build an in-memory BM25-style index from `SearchDocument(id, text, metadata)` records. `build_search_index(docs)` returns a mutable `SearchIndex`; `add(doc)` replaces by ID, `remove(id)` removes, and `search(query, limit=10)` returns `(document, score)` pairs. Uses the shared `search_tokens` function, with no conversation, disk, or network dependency. `parse_query` retains the old separate parser; phrase/required/excluded constraints are not enforced by `SearchIndex.search`. This is not a persistent index. Conversation adapters live in `forbantearny.conversations`. The old ApexDev search and index tokenizer import paths have been retired.

## Unified ranked and Boolean search

`build_search_index(docs, tokenizer=index_tokens)` retains stopwords for the former inverted-index behavior; the default still removes stopwords via `search_tokens`. `SearchIndex.match(query, mode="and")` returns `SearchDocument` records, ranked by raw summed query-term counts, with ties by document ID; `mode="or"` matches any term. Invalid modes raise `ValueError`. `SearchIndex.search` retains BM25 scoring and prior insertion-order tie behavior. Both use one ordered term-to-document postings map, maintained on add/remove/replacement; use `sorted(index.postings)` for vocabulary. The serialized `to_dict` shape remains unchanged and does not include the tokenizer or postings. Treat tokenizer and derived fields as fixed/internal state for a built index; rebuild to change policy. This is still memory-resident. Conversation callers use `conversation_documents` before constructing an index. The retired `apexdev.indexes.inverted`, `postings`, and `term_dictionary` paths are not compatibility aliases.

## Conversation records and export processing

`forbantearny.conversations` is independent of the old ApexDev package. `load_conversations(path, *, active_only=False)` reads flat message lists or mapping-style exports. `Conversation` and `Message` retain existing fields, metadata and whitespace-based token counts. `dump_conversations(conversations, path)` writes JSON. `infer_active_path(conversation)` estimates the deepest branch (not an authoritative selected branch); `filter_to_active_path` retains those messages. `split_by_tokens` / `split_many` produce overlapping message chunks, `preprocess_sentences` / `to_tsv` produce sentence records, and `conversation_documents` / `chunk_documents` adapt records to shared search. `split_message_sentences` preserves the distinct legacy uppercase-boundary heuristic; it is not the same as `language.split_sentences`.

```python
from forbantearny.conversations import load_conversations, conversation_documents
from forbantearny.search import build_search_index

conversations = load_conversations('conversations.json')
index = build_search_index(conversation_documents(conversations))
for document, score in index.search('mountain'):
    print(document.text, score)
```

All former `apexdev.conversations.*` and `apexdev.core.models` / `loader` imports migrate to this module. `load_shard(path, active_only=True)` becomes `load_conversations(path, active_only=True)`. This is a local, standard-library parser and transformations (shared search uses the shared tokenizer); no network, no model, no new dependency. See CONSOLIDATION.md for exact retirement and validation.

## Analytics, preprocessing and code signals

- `forbantearny.analytics`: `type_token_ratio(text)`, `moving_ttr(texts, window=5)`, `top_terms(text, n=20, stopwords=None)` reuse `language.index_tokens` with the former lexical metrics policy. `role_counts(conversations)`, `role_token_counts(conversations)`, `daily_role_tokens(conversations)`, `rolling_average(values, window)`, `conversation_output_trend(conv, window=7)` and `message_payload(msg)`, `conversation_payload(conv)`, `corpus_payload(conversations)` preserve legacy counting/heuristics. Counts are whitespace words, not model tokens; payload is an unvalidated heuristic, not a measure of meaning. `write_trend_svg(values, out_path, width=640, height=320)` writes the existing simple chart.
- `forbantearny.language.text`: `normalize_text(text)` applies NFKC and squeezes whitespace per line; `normalise_text(text, remove_citations=True, squeeze_whitespace=True)` retains the distinct citation-removal/whole-text squeezing policy. `normalize_title`, `normalize_role`, `strip_markdown_fences`, and `split_lines` preserve their original behavior. Choose the policy explicitly.
- `forbantearny.conversations`: `content_hash(text)` hashes the entire string with SHA-256. `dedupe_messages(conversations)` removes only repeated records within each conversation whose fields match except ordinal; same text with distinct IDs, conflicting same-ID records, and identical records in different conversations are retained. `preprocess_file(path, *, dedupe=False, normalize=False)` returns `DedupeResult(conversations, dropped_message_ids)`. Both transformations are opt-in; deduplication precedes lossy normalization. The legacy CLI accepts `--dedupe` and `--normalize`; `--no-dedupe` still works. Loaded records are preserved by default, but the loader itself still projects text from exports (including dropping non-text mapping nodes). `extract_code_windows(conversations, radius=2, min_score=5.0)` returns CodeWindow records.
- `forbantearny.code_inspection`: `detect_code_signal(text, content_type='text')` and `extract_snippets(text)` provide independent heuristic detection and snippet records; no code execution. The old `apexdev.code_inspection.task_classifier` remains distinct.

All prior analytics/preprocessing/core normalizer and code signal/snippet imports migrate to the modules above; the old `lexical_metrics.tokens` is replaced by `language.index_tokens`. No compatibility shims. The existing ApexDev CLI `analytics`, `preprocess`, `code-windows` and `extract` commands still work on synthetic input. The separate `output-trends` CLI family points to a previously absent implementation and remains unresolved. See CONSOLIDATION.md and BACKLOG.md.

## Markdown and spreadsheet exports

- `forbantearny.language.text`: `strip_frontmatter(markdown)`, `markdown_word_count(markdown)`, `heading_outline(markdown)` preserve the former Markdown tools' regex policies (not a full Markdown parser).
- `forbantearny.spreadsheets`: `write_csv(path, rows)`, `write_xlsx(path, sheets)` accept mappings; `write_workbook(path, sheets)` accepts an iterable of `(sheet_name, rows)` pairs with rows as iterables of cells. No conversation dependency. `csv_to_xlsx(input_path, output_path, sheet_name='Sheet1')`, `xlsx_to_csv(input_path, output_path, sheet=None)`, `xlsx_to_csvs(input_path, output_dir)` preserve CSV/XLSX policies, including formula strings and first-sheet default. openpyxl is imported on demand; workbook readers close handles after export. Existing parent-directory creation conventions remain unchanged.
- `forbantearny.conversations`: `message_to_markdown`, `conversation_to_markdown`, `conversations_to_markdown`, `conversations_to_workbook` retain the old conversation presentation and use generic workbook writing. Duplicate conversation titles retain separate sheets (openpyxl disambiguation).

The old `apexdev.documents.markdown`, `markdown_tools`, `spreadsheets`, and `spreadsheet_tools` paths are retired. Existing CLI Markdown summary and conversion registry now import the shared functions. Exporting multiple worksheets can overwrite filenames after sanitization; formula interpretation and invalid sheet titles retain previous behavior. See BACKLOG.md.

## Audio analysis and sample composition

`from forbantearny.audio import rms, estimate_pitch, crossfade, shift_speed`. Array-only analysis (RMS, bounded autocorrelation with confidence), equal-power concatenation and speed/pitch mutation with consistent audio pair conventions. See [AUDIO.md](AUDIO.md) for exact contracts and `python scratch/gensound/sound_terrarium.py` for voice/keyboard navigation, autonomous sound encounters, capture, breeding and WAV export. Synthetic and simulation tests passed; GUI/audio hardware unverified.

## Workspace maintenance

Managed standalone utilities in `scripts/`: `workspace_sync.py`, `workspace_inventory.py`, `workspace_submit.py` and development-side `workspace_accept.py`. They reuse the installed hash baseline and Git ignore semantics. See [WORKSPACE_SYNC.md](WORKSPACE_SYNC.md) for submission scope, conflict behavior and verification limitations.
