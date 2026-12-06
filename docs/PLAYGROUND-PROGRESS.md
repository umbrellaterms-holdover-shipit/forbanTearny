# Playground progress

## Build 1 — initial catalogue

Status: initial baseline committed; discovery is continuous. Reviewed source trees for all 11 repositories during the capability audit and rechecked main and relevant feature branches. The catalogue contains 102 initial stable IDs, source paths, preliminary dependency/asset notes and intended toy behavior. Grouped and ambiguous experiments still require individual implementation-level inspection, exact dependency/consumer mapping and verified assets. The catalogue is not exhaustive or a runtime test report.

User decision (2026-12-06): user-owned code may be made public through forbanTearny. Third-party redistribution rights, credentials and personal data remain separate. Updated plan accordingly. No private implementation transferred yet.

Validation: catalogue row format and unique IDs checked in the authoring operation; repository tree listing reviewed. No code executed, no Windows/device verification and no ZIP build created. Existing archive Build 0022 metadata unchanged.

Next: Build 2, Java project and File Byte Explorer. Keep the inventory open and add discoveries alongside actual toys.

## Build 2 — File Byte Explorer

Status: implemented. One IDEA Java module, separate entry points for launcher and toy, plus core regression. No external dependencies. Read-only explicit file selection, bounded 16 MiB load via SwingWorker, built-in sample, adjustable byte window, whole-file or window histogram, hover counts and hexadecimal/ASCII offsets. ByteMaterial exposes read, histogram, hex and sample functions independently. The bounded whole-file histogram and window formatting run on EDT after file load; interaction performance on Windows needs checking.

Validation: reconstructed exact Java sources in Linux JDK 21 and compiled with javac --release 17. ByteMaterialTest passed (histogram, empty, partial ranges, hex/ASCII, file roundtrip, oversize rejection). GUI launched under Xvfb for four seconds without a reported exception; deliberately stopped by timeout. All four source/test Git blob hashes compared with tested local files before commit. No interactive mouse/file chooser test or Windows/IDEA run performed. No downloads, paid calls or archive changes.

Next: Build 3, interactive Python shell with discoverable command tree and real shared capability adapters.

## Build 3 — interactive Python shell

Status: implemented in src/forbantearny/playground/. Standard-library interactive command parser and loop, shared callable registry, contextual help/discovery, named instances, reset/close, Windows path handling and optional readline completion. Three groups: existing config/resource resolution and model inventory, existing language tokenizers, and bounded in-memory byte inspection. The terminal is a consumer of the registry, not its implementation. No argparse, dependency downloads, network calls, hardware initialization or archive changes.

Validation: six focused regression cases authored (parser, session lifecycle, existing config and language operations, invalid commands/completion, direct registry invocation). Source inspected and static file shape checked before commit. Tests were not executed in this turn: the execution container has no checkout and cannot resolve GitHub; Windows/IDEA and real model inventory also remain unverified. Run the command in PLAYGROUND-SHELL.md locally. No claim of a passed test suite. Standard Windows Python may lack readline; completion gracefully unavailable. Byte state is bounded per instance, not a global memory budget.

Next: Build 4, persistent Java/Python bridge. Address any regression failures first. Use the registry's describe/new_instance/invoke/reset functions directly.
