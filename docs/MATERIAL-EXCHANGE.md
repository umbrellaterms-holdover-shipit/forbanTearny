# Material exchange and persistence

Current-source baseline 9d13620359a441800117d2f09fef8153f018556c. Proposed extensions are explicitly marked; see roadmap M01/M06/M10.

## Three distinct kinds of state

| Kind | Current example | Meaning |
|---|---|---|
| Retained value | MaterialShelf | Read repeatedly, replace deliberately |
| Collection | AtlasCabinet | Named saved specimens, lineage and explicit removal |
| Transport | NativeFileChannel, BodyIpc | Acknowledged messages or time-varying sensor/motor exchange |

Do not use a retained shelf as a real-time stream, or a message queue as a durable collection.

## MaterialShelf (implemented source contract)

java/src/capabilities/MaterialShelf.java. Default location: user.home/.forbantearny/material-shelf.bin. Explicit single slot, non-consuming reads. Material holds name, origin, byte array and offset; arrays are cloned on construction and access. Length 1–4 MiB, offset 0 through length minus one, name nonblank <=160 Java characters, origin <=160 characters. SHA-256 covers a four-byte big-endian offset followed by the exact byte sequence. Name and origin are not identity.

Binary version magic 0x4d415431; Java DataOutputStream encoding: name UTF, origin UTF, offset int, length int, bytes, identity UTF. Read validates size, version, bounds, checksum and absence of trailing bytes. Writes use temporary file and atomic replacement when supported; ordinary replace fallback is not equivalent crash protection. Concurrent publishes deliberately replace a single slot, but UI should make overwrite semantics clear. No network, automatic publication or Git staging.

Actual consumers:
- Keflex Atlas publishes current material or selected specimen, and other explicit output/discovery paths; reads into Prism at the stored offset.
- File Byte Explorer publishes its visible slice with offset zero; reads the shared byte sequence and restores offset.
- File Creature publishes selected genome at offset zero; hatches a bounded circular region from the shelf material at its offset. This is a transformation, not exact restoration of an arbitrary whole file.

MaterialShelfTest covers the primitive; full interactive cross-app tests remain open. Current shelf actions include synchronous I/O on EDT; migrate to appropriate ordered/replaceable background operations.

## AtlasCabinet (implemented source contract)

java/src/capabilities/AtlasCabinet.java, UI in toys/KeflexAtlas.java. Default user.home/.forbantearny/atlas-cabinet.bin. Up to 128 items, 4 MiB/item, 16 MiB total exact bytes. Each specimen has UUID, name, immutable bytes, offset, up to two existing parent IDs and recipe. Parents must precede children; removal is leaf-only. Existing cabinet is loaded as a snapshot; save serializes the whole collection. Invalid file is not silently replaced by Atlas. No full geometry, UI or neural state restoration is promised from stored bytes.

Binary magic 0x41544331, count then specimen records: id/name/recipe Java UTF strings, offset, parent count, parent UTF strings, byte length, bytes. Bounds, parent references, unique IDs and trailing content checked on load. No per-record checksum currently. Two independent loaded writers can overwrite one another; atomic rename does not resolve stale snapshots. Roadmap M01 defines repair and tests. Preserve old format and existing material; no automatic data migration.

## Workspace versus material

A workspace contains panes, layout, source links, selected processors and configuration. A specimen contains material. A recorded simulation or graph checkpoint contains state. These are not interchangeable. Overtone uses user.home/.overtone/workspace.xml; Atlas has its own layout and cabinet. Preserve original formats unless a documented migration is deliberately chosen. Save immutable references or exact snapshots where appropriate, never pretend a lens preview contains the full original input.

## Proposed exchange evolution

Start from two real consumers and add the minimum contract needed. A passage transfer requires exact text encoding, source/document identity, anchor and retrieval revision; it must not expose private corpus data in telemetry. A tensor transfer requires shape, numeric encoding, byte order and semantics. Audio requires sample rate, channel count, frame layout and amplitude scale. Geometry requires coordinate convention, dimensions and connectivity or topology. An arbitrary byte material can be interpreted as any of these only through an explicitly chosen conversion; never infer semantic meaning from a file extension alone.

Preserve original shelf readers. If typed metadata becomes necessary, use a versioned optional envelope or separate contract with clear compatibility and bounds. Do not make a central schema for every potential object before a real caller exists. A new exchange consumer must describe lossy transformations, limits, ownership, and behavior on malformed or missing input.

Potential first workflows (not implemented): exact passage to Atlas; Atlas output to Ganglion weights with explicit shape and encoding; audio block to Overtone with sample rate and channels. Use opt-in explicit actions. No automatic source directory scans, model calls or remote transmission.

## Acceptance and privacy

Use synthetic fixtures, including zero/maximum offsets, malformed size, truncation, unknown version, integrity mismatch, concurrent write/reload, and independent child processes. Show exact roundtrip versus transformed output. Never publish actual file names, byte payloads, passages or file paths in usage logs or job management reports. Full local private data stays out of Git.


### Overtone consumer (implemented source)

Explicit source/mixer menu offers raw-byte sonification at 8/24/48 kHz (unsigned byte centered at 128, one mono sample per byte, circular starting at offset, up to 480,000 samples) or validated WAV at offset zero. Retains exact converted or imported WAV under ~/.overtone/shelf-audio by content identity so workspace restoration cannot silently follow a replaced shelf. Shared selected source/mix is explicitly recent mono PCM16 WAV, bounded to 480,000 samples, original rate, channel downmix as already represented by Overtone. WAV metadata is intrinsic to bytes; no new shelf format. Background I/O and deliberate shared operation telemetry. No cache eviction yet; saved workspaces may refer to retained WAVs. Raw material and sonification are not reversible identity claims.
