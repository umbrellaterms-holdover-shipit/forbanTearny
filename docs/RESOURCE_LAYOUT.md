# Resource layout (Build 0021)

`assets/` is for persistent reusable information, classified by meaningful type. Application source, templates and static files stay with the application; dedicated fixtures stay with tests. `apex-ignore/` is for machine-local resources, downloaded weights, private data and generated state. Do not use it as a second asset catalogue.

| Former recovery destination | Current destination |
|---|---|
| assets/dumbmachine_learning/schema.sql | assets/schemas/dumbmachine_learning.sql |
| assets/wander/schema.sql | assets/schemas/wander.sql |
| assets/character_lab/character_name_pools.json | assets/datasets/character_name_pools.json |
| assets/model_training/config.yaml | assets/configurations/model_training.yaml |
| assets/flowtext/dags/cw7v2.json | assets/datasets/dags/cw7v2.json |
| assets/violint/you_dont_need_to_think*.wav (four known names) | assets/audio/ (same names) |
| assets/apexdev/fixtures/sample_conversation.json | tests/fixtures/sample_conversation.json |
| assets/character_lab/frontend/ | apps/character_lab/frontend/ |
| assets/flowtext/frontend/ | apps/flowtext/frontend/ |
| assets/wander/templates/ | apps/wander/templates/ |
| assets/wander/static/ | apps/wander/static/ |

## Local migration and recovery

After applying the build, run `python scripts/recover_assets.py` from your checkout. Use this version, not an earlier downloaded copy. It finds the project root and sibling original repositories; it moves the known recovered local files by copying and comparing SHA-256 before removing the old copy. Existing identical destinations are accepted; different destinations are reported and both copies retained. Unrecognized assets, excluded local files, oversized files and unvisited link/cache/dependency directories are left alone. No backups, prompts, downloads, or original repository writes. Avoid concurrent editing during recovery. It requires the canonical `assets` directory (custom overrides are refused rather than silently ignored).

The script then searches for original files using known repository/path rules; ambiguous different bytes are not guessed. Frontend recovery preserves file names, relative paths, lockfiles and build metadata; it excludes known credential files, private state, caches and installed dependencies, and can retain existing compiled dist files for offline use. This is a filename-based exclusion policy, not a secret scanner. Inspect recovered material before sharing it. No npm install or frontend compilation is performed; the report identifies absent dist/index.html for discovered frontends. Old local directories are removed only if empty. Unclassified local files may need a later explicit migration.

The report is `apex-ignore/asset_recovery_report.json`, recording original source locations, destination paths, hashes and relocation outcomes. The archive contains no original recovered source assets; actual original file formats, database initialization, frontend builds and model training remain unverified. Tests use synthetic files only. The Python consumers are patched in the build rather than by the local script.

## Local storage migration (Build 0021)

After syncing, close all applications, model downloads, IPC producers/consumers and sync processes, then run `python scripts/migrate_local_storage.py` from the project root. It is standalone and uses only the standard library. The canonical destination mappings are:

| Previous | New |
|---|---|
| models/ | apex-ignore/models/ |
| data/ | apex-ignore/data/ |
| var/ | apex-ignore/runtime/ |
| workspace/ | apex-ignore/data/workspace/ |
| src/data/reports/ | apex-ignore/data/pastoral_sim/reports/ |

Existing relative names are preserved, including database sidecars and model files. The script preflights all destinations, refuses different existing bytes, overlapping sources, links/junctions and noncanonical overrides, then relocates files on the same volume without backups. It removes old directories only when empty. Identical destination files are retained and the old duplicate removed. It can be rerun after interruption; this is not a globally atomic transaction. Run with the workspace idle. The script adds ignore rules without replacing the user's `.gitignore`. Recovery excludes `.npm-cache` and `_cacache` directories; existing caches are retained for offline use.

`paths.cache` and `paths.secrets` are now available for new code, but root `openrouter.key`, FlowText's key within its data directory, external ApexDev credentials, and `.apex-ignore/forbantearny-sync/` are not consolidated into new credential/sync conventions in this build. Moving the data directory includes any FlowText key already there, but no credential contents are logged or uploaded. The current standalone sync utility still needs its original state. Legacy paths embedded in user YAML, absolute machine-specific paths, application instance folders and arbitrary custom locations are not rewritten. Audit these as applications are exercised; do not assume every legacy program is operational. No actual local user files were moved by the cloud build.

 The backend Python packages remain at their existing import paths; only frontend/template/static destinations change. Keep both `/apex-ignore/` and `/.apex-ignore/` in the local gitignore.


## Later native application state (2026-12-07)

The original Build 0021 migration above remains historical; newer native apps also have explicit user-home state. Atlas Cabinet and MaterialShelf default to user.home/.forbantearny/atlas-cabinet.bin and material-shelf.bin respectively; Overtone uses user.home/.overtone/workspace.xml. These are private local data, not shared repository assets. See [material exchange](MATERIAL-EXCHANGE.md) for formats and known concurrent-writer risk. Integrated app compiled artifacts and local logs live in java/out/integrated-apps/<app>; retention improvement is proposed, not implemented. Preserve existing world/vault/configuration sibling directories until paths and migrations are verified. Raw usage and full paid inference archives stay Git-ignored under telemetry; never apply cache pruning to them. See [integrated applications](INTEGRATED-APPLICATIONS.md) and [telemetry](PLAYGROUND-TELEMETRY.md).
