# Mixer design

The mixer should be a dockable sound producer, not a global fixed panel or a decorative meter. Multiple independent mixers should be possible.

## Channel strip
- Named, color-coded, reorderable channels; each selects an audio source.
- Vertical dB fader, unity detent/reset, precise numeric input, pan/balance, mute and solo.
- Stereo peak and RMS meters with consistent dB scales, peak hold, smooth meter ballistics, and clear clipping indication. Use the actual pre/post-fader signal, not decorative animation.
- Channels appear only when added; horizontal scrolling for large mixers, responsive compact mode for narrow panes.

## Master
- Distinct master strip with stereo meters, gain and clipping indication. Explicit opt-in monitoring, off by default to avoid microphone feedback.
- Mixer output becomes a source for any analysis processor, recorder or another mixer. Prevent circular routing initially.
- Shared sample clock, block-based stereo PCM, resampling and per-source read cursors. WAV tracks need explicit transport/loop semantics, not repeated snapshots. Mic sources must be shared without reopening devices.
- Internal float headroom, report peaks above full scale before output limiting; distinguish clipping prevention from dynamics processing.

## Implementation order
1. Define continuous audio source contracts and test deterministic block mixing, stereo pan, gain, mute and solo, clipping and cycle rejection.
2. Build beautiful responsive channel strips driven by actual mixed samples. Master source selectable by amplitude graphs.
3. Add explicit monitoring and WAV playback/loop controls; verify audio device latency and lifecycle on Windows.
4. Recording and advanced routing later.

No mixer functionality is claimed by this design document.
