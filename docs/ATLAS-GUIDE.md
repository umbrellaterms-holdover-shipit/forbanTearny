# Keflex Atlas: instrument guide

Source baseline 9d136203 (2026-12-07 Pacific). Entry point java/src/toys/KeflexAtlas.java::openWindow; also available through Playground and a standalone main. Source-observed controls below, not a verified Windows walkthrough.

## Three experiences

**Prism** is the default low-friction experience. Use Sample for built-in material or Open file for a nonempty file up to 4 MiB; Discover explicitly selects a folder and obtains a bounded byte region. The creature, spatial geometry, RGB and byte-waveform manifestations interpret the same material. Move the byte cursor with arrows, inspect the current byte, toggle individual bits and watch the manifestations change. Rewind restores the original material. Sound requires a usable local audio device. Keep saves a named exact material snapshot, not a screenshot.

**Expedition** offers six discovery cards: Turtle, RGB, spatial walk, automaton, height field and spectrum. Choose current material, selected Cabinet specimen or an explicitly chosen local folder. Explore makes a bounded sample; Small mutations permits one-bit variants; Wander requests new cards every five seconds until stopped or the experience is left. Hold protects a card while exploring. Open takes it to Prism; Keep stores its sampled material; Shelf publishes it for another instrument. Sampling is seeded internally and describes measured distinct bytes and Shannon entropy, not aesthetic quality. Unkept discoveries are ephemeral.

**Laboratory** is the detailed patch workspace. Open A/B/C chooses byte banks. Cursor offset, sample count, conditioning text and ingest control the interpretation. Add a lens from the palette; drag the tab grip to reorder or split. Source chooses bank or upstream lens, Pin freezes input, Mix combines a second source, Output selects encoding/preview, and Lens settings adjust interpretation. Immediate cycles are disallowed; delayed feedback permits a separate clock boundary. Step, Run, Reset and Timing operate the feedback clock; Sweep moves through material. Draw or Sculpt freezes editable output, spatial undo/redo permits local edits. Explicitly return to live input when desired. Save layout saves configuration, not all material or editable geometry.

## Data and semantics

KeflexLenses evaluates selected interpretations of material. AtlasMaterial encodes output; AtlasMix transforms bytes; AtlasHistory and AtlasTrace retain interpretation history; AtlasSpatial and AtlasSpaceCanvas support geometry; AtlasCreatureCanvas supports animated anatomy. Do not infer semantic equivalence between outputs merely because they use the same bytes. A mutation or sculpted output may produce new material rather than preserve the original.

Cabinet: Keep current material, Open in Prism, Family, Export material, Remove leaf. Parents are existing specimen IDs; deletion is restricted to leaves. Shelf is a retained shared slot, not a collection. See [MATERIAL-EXCHANGE.md](MATERIAL-EXCHANGE.md) for exact formats, caps and identity.

## Examples

1. Start with Sample, switch one bit, compare the four manifestations, rewind, keep whichever variation interests you.
2. Visit Expedition, hold an interesting spatial form, explore again, open it in Prism, then keep it or publish to Shelf.
3. In Laboratory connect one lens's encoded output into another, compare against the original bank, then use Step for a delayed feedback chain. Save layout if the arrangement is worth revisiting.
4. Publish material to Shelf; open File Byte Explorer to inspect exact bytes or File Creature to hatch its bounded circular region. A hatched region is not a byte-for-byte restoration of a large file.

## Known limitations and pending improvements

Full application compilation and actual Windows interaction remain unverified for latest changes. Cabinet concurrent stale writers can lose saved specimens; avoid simultaneous Atlas writers until M01 is addressed. Hidden laboratory evaluations and creature ticks can consume CPU; M02 targets dependency-aware visibility and asynchronous evaluation. Shelf I/O and Cabinet saves currently include EDT work. Layout alone does not guarantee restoring sculpted geometry, actual material or full live graph state. No automatic publication or model/network operation.

Regression source: AtlasCabinetTest, AtlasExpeditionTest, MaterialShelfTest and relevant lens/mix/space fixtures in java/tests. Record execution independently. See [roadmap](IMPROVEMENT-ROADMAP.md) and [runtime lifecycle](RUNTIME-LIFECYCLE.md).
