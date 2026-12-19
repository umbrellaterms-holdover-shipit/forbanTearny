# forbanTearny

A personal computational environment: reusable computational capabilities, interactive Java instruments, full applications, and historical Python experiments. Open the repository root in IDEA and run the existing Playground configuration or `java/src/Playground.java`. Full Overtone, Maritime Age and Chatterbox applications launch from the existing grid using installed local dependencies. Ganglion is now a standalone application in its own repository (see [docs/GANGLION-REPATRIATION.md](docs/GANGLION-REPATRIATION.md)). No second launcher or automatic downloads are required.

**Start with [the documentation map](docs/DOCUMENTATION.md).** See [architecture](docs/ARCHITECTURE.md), [developer and operator guide](docs/DEVELOPMENT-GUIDE.md), [integrated applications](docs/INTEGRATED-APPLICATIONS.md), and the [macro improvement roadmap](docs/IMPROVEMENT-ROADMAP.md). The roadmap separates proposed changes from verified behavior.

## Historical Python consolidation

One shared src, apps, scratch, tests and scripts directory. See [experiment families](docs/EXPERIMENTS.md). Existing importable library names are retained. Install with `python -m pip install -e .` using Python 3.12.10 (the packaging target). Run scripts from the project root after installation. Original paths are recorded in migration-map.json; the dependency audit retains original paths. Identical files at the same destination were deduplicated; distinct collisions were renamed. The Python-only input does not contain all runtime assets. Existing path assumptions and dependencies may need further adjustments; runtime tests were not run.

## Renamed collisions
- combined-python-project/keflerGids/keflerGidsGreen/src/EMDRemember/ui.py → src/EMDRemember/ui_keflerGidsGreen.py
- combined-python-project/keplerChord/tests/test_cli.py → tests/test_cli_keplerChord.py
- combined-python-project/nerbyVicks/tests/conftest.py → tests/conftest_nerbyVicks.py
- combined-python-project/nerbyVicks/tests/test_config.py → tests/test_config_nerbyVicks.py
- combined-python-project/pez3/tests/test_cli.py → tests/test_cli_pez3.py
- combined-python-project/verbyNicks/src/scratch/beeziibaez.py → scratch/visualization/beeziibaez_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/crystalrectangle.py → scratch/visualization/crystalrectangle_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/filepitcher.py → scratch/speech/filepitcher_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/gensound7.py → scratch/gensound/gensound7_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/mapgrower.py → scratch/worlds/mapgrower_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/recsentences.py → scratch/speech/recsentences_verbyNicks.py
- combined-python-project/verbyNicks/src/scratch/retetatat.py → scratch/rules/retetatat_verbyNicks.py
## Shared capabilities

See [docs/CAPABILITIES.md](docs/CAPABILITIES.md). Run `python scratch/demos/check_local_models.py` after installing the project to inspect local speech assets. The base project does not include model weights. Install optional dependencies only when explicitly needed; requesting every extra may trigger downloads or native builds and is not the normal development workflow.

For original resource recovery, run `python scripts/recover_assets.py` to migrate previously recovered resources and locate missing originals. See [resource layout](docs/RESOURCE_LAYOUT.md).

After syncing Build 0021, close running apps and run `python scripts/migrate_local_storage.py` to migrate old local storage and add cache ignore rules. See [resource layout](docs/RESOURCE_LAYOUT.md) for conflict handling and remaining legacy paths.

For local updates and source submissions, see [workspace synchronization](docs/WORKSPACE_SYNC.md). Use `python scripts/workspace_submit.py` before pulling if you have local changes to submit.

## Playground development

All contributors and development agents must follow [AGENTS.md](AGENTS.md) and the [Playground build plan](docs/PLAYGROUND-PLAN.md), including its mandatory telemetry acceptance checklist. New or changed instruments must include usage telemetry as part of the same build. Session files belong in local, Git-ignored `telemetry/sessions/`; do not commit or upload them.

## Current policy: private local telemetry and paid conversation retention

The user's latest instruction supersedes earlier tracked-telemetry rules. All generated usage JSONL and full paid inference archives are local-only under `telemetry/` and ignored by Git. Preserve existing data; do not delete or rewrite historical tracked sessions, force-add new records, or automatically upload them. Local workers read usage data directly; remote planning can use user-provided summaries, not assume new logs arrive in Git. Full paid conversations are retained without pruning, including exact messages/request options, provider replies (all fields returned, including reasoning if provided), tool commands/results and failures. Never include authorization headers or keys. Logs can contain source text and are not public telemetry.

The only authorized trackable colony-runtime projection is `jobs/colony-management.json`, subject to the fixed allowlisted schema and rules in AGENTS.md; no automatic staging or uploading is authorized.
