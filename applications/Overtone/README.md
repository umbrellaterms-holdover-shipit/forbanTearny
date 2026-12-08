# Overtone — Dockable processor workspace

Open the project in IntelliJ IDEA with JDK 17+ and run Overtone.java. Run.bat also works. No new dependencies.

- Click + Processor or the Amplitude graph toolbar tile to add a tab. Drag the tile to create a processor at a specific location.
- Drag any tab: drop on a tab strip to reorder, center to join the group, or any edge to split. A violet overlay previews the destination. Drag dividers to resize. Closing the last tab of a group collapses its split.
- Each graph independently selects a microphone or imported WAV. Shared sources retain one capture per source identity, including hidden tabs. Only visible graphs repaint. Default and explicit microphones may alias the same hardware.
- Live microphone displays ten seconds at 48 kHz or 44.1 kHz fallback. WAVs are decoded to 16-bit mono PCM (30 million frames maximum). No monitoring or playback.
- Layout is saved between runs; no detached windows.
- See MIXER-DESIGN.md for the proposed next processor. The mixer is not implemented in this commit.

## Tests
`javac --release 17 -d out src/*.java tests/WorkspaceTest.java`
`java -cp out WorkspaceTest` (requires graphical desktop; Linux can use xvfb-run).
Tests cover tab group splits, merging, reordering, close/collapse, source reference counts, and an actual Robot mouse drag with a drop-preview assertion. Windows microphone hardware and native desktop behavior remain unverified.

## Sidewinder
Add or drag Sidewinder from the processor toolbar. The horizontal capture interval is 0.01–25 seconds between complete captures. The vertical capture length is 1 PCM sample through 25 seconds of contiguous audio; enter seconds or an integer followed by `samples`. Sliders use logarithmic scaling. Positive amplitude extends outward, negative inward. Live capture boundaries are aligned to the source sample clock; the display shows the latest complete capture at workspace refresh cadence, not every intermediate image at 100 Hz. WAV captures advance from the beginning at real-time speed and hold the final complete capture. Changing a source resets capture state. The shared microphone retains 51 seconds of history so overlapping or widely spaced captures can be extracted without changing the amplitude graph's ten-second window. Long windows preserve min/max per angular bin rather than drawing millions of individual points.

`javac --release 17 -d out src/*.java tests/*.java`
`java -Djava.awt.headless=true -cp out SidewinderTest`

## Mixer and dark workspace

Drag or click Mixer in the toolbar. The workspace uses flat dark tabs and dividers, a vector logo and an optional amplitude Fit scale. Add channels, pick microphones or WAVs, drag dB faders (double-click for 0 dB), pan, mute, solo and view stereo peak/RMS meters and latched clipping. Master gain and monitoring are separate. WAVs loop automatically; monitoring is off by default (use headphones). Mix output is available to amplitude and Sidewinder processors as a mono analysis view. Multiple mixers work independently; mixer-to-mixer routing is not yet enabled. Inputs are currently mono; monitoring is 48 kHz stereo, with hard clipping to 16-bit PCM only at the output device. Windows device behavior, drift and latency still need testing.

Mixer test: `java -Djava.awt.headless=true -cp out MixerTest`. The mixer and workspace tests passed locally before integrating the concurrently added Sidewinder processor.

## Amplifier

Click or drag Amplifier into the workspace. Select a microphone, WAV or processor output; set gain from −60 to +60 dB with the slider or numeric field, reset to 0 dB, or bypass. Input/output peak and RMS are derived from the actual audio, with a latched over-full-scale indicator. Float samples retain headroom; only device playback clips. Gain changes are ramped across one 10 ms block. The output appears in source menus as a new mono stream and can feed graphs, Sidewinder, mixers or other amplifiers. Routing cycles are rejected, including through mixers. WAV inputs loop; audio continues when the tab is hidden. The current source bus is mono, including mixdown views, so stereo routing is not preserved between processors. Windows device behavior remains unverified.

Amplifier regression test: `java -Djava.awt.headless=true -cp out AmplifierTest` after compiling src/*.java and tests/*.java.

### Sidewinder centroid trajectory
The default Trajectory view draws one connected vertex per completed capture, including intermediate captures between UI refreshes. Both overlays the original waveform; Waveform shows it alone. Mass modes are absolute amplitude, squared amplitude (energy), or signed first harmonic normalized by absolute mass. The centroid is calculated from original PCM, not display peaks. History is 0.1–120 seconds of audio time, Gain magnifies displacement, Inertia is an exponential time constant (0 disables smoothing), Fade controls age-based opacity, and Clear trace starts a new trace. Changing capture settings, source, mass or inertia resets the trace. Overlapping windows incrementally update the angular moment. A gap beyond retained source history or 256 captures resets the trail rather than connecting unrelated points. Hidden Sidewinder tabs continue tracing. No mass produces a point at the origin.

## Monitor output and workspace persistence
Each mixer has an Output menu beside Monitor. Choose the system default or a playback endpoint such as headphones or speakers. The list is refreshed whenever it opens. Switching a live monitor restarts only that mixer's playback. For Virtual Audio Cable, select the cable's recording endpoint as a channel input, then your physical headphones/speakers as Output. Avoid monitoring back into the same cable. Playback requires 48 kHz stereo PCM support; an unavailable or incompatible endpoint reports failure rather than silently using the default.

On normal application close, Overtone saves the workspace to `~/.overtone/workspace.xml` and restores it at the next launch: split tree and divider ratios, tabs and active processor, WAV paths, input routing, mixer channels and controls, output endpoint, amplifier settings and Sidewinder settings. Missing sources are represented by silent placeholders; reconnect by selecting an available source. Monitor playback is deliberately off at launch to avoid accidental feedback. Audio history, clipping indicators and trails are not persisted. Delete or rename the XML file to reset the workspace. No extra dependencies.

Playground integration automatically checkpoints changed workspace configuration every 1.5 seconds and on normal close, using the same local XML. This also protects most edits if the IDE terminates the child process without a normal window-close event. On restore failure an unreadable file is backed up before new saves are allowed. Monitoring still starts off.
