package capabilities;

import java.util.*;

/**
 * Bounded stereo distance/pan mixing for nearby sound creatures.
 * Produces a deterministic stereo NativeAudio.Clip from creature positions and clips.
 */
public final class TerrariumMix {
    public static final int RATE = SoundTerrarium.RATE; // 22050
    public static final int MAX_VOICES = 8;
    public static final double MAX_HEAR_DIST = 500.0;
    public static final double MAX_SECONDS = SoundTerrarium.MAX_SECONDS; // 1.5

    private final SoundTerrarium terrarium;

    public TerrariumMix(SoundTerrarium terrarium) {
        Objects.requireNonNull(terrarium, "terrarium must not be null");
        this.terrarium = terrarium;
    }

    /**
     * Mix stereo audio from all audible creatures relative to listener position.
     * Returns a stereo NativeAudio.Clip at RATE (22050 Hz).
     * No device playback; pure mixing.
     */
    public NativeAudio.Clip mix(double listenerX, double listenerY) {
        List<SoundTerrarium.Creature> all = terrarium.getInhabitants();
        List<SoundTerrarium.Creature> audible = new ArrayList<>();

        for (SoundTerrarium.Creature c : all) {
            double dx = c.x - listenerX;
            double dy = c.y - listenerY;
            double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist <= MAX_HEAR_DIST) {
                audible.add(c);
            }
        }

        // Sort by distance ascending, limit voices
        audible.sort(Comparator.comparingDouble(c -> {
            double dx = c.x - listenerX;
            double dy = c.y - listenerY;
            return Math.sqrt(dx * dx + dy * dy);
        }));
        if (audible.size() > MAX_VOICES) {
            audible = audible.subList(0, MAX_VOICES);
        }

        // Determine output block length
        int maxClipFrames = 0;
        for (SoundTerrarium.Creature c : audible) {
            if (c.clip.length > maxClipFrames) {
                maxClipFrames = c.clip.length;
            }
        }
        if (maxClipFrames == 0) {
            // No audible creatures – return empty stereo clip (silence)
            return new NativeAudio.Clip(new float[0], RATE, 2);
        }
        int blockFrames = Math.min(maxClipFrames, (int)(MAX_SECONDS * RATE));

        // Mix into stereo output buffer
        float[] output = new float[blockFrames * 2];

        for (SoundTerrarium.Creature c : audible) {
            double dx = c.x - listenerX;
            double dy = c.y - listenerY;
            double dist = Math.sqrt(dx * dx + dy * dy);

            // Distance attenuation: quadratic falloff from 1.0 at distance 0 to 0 at MAX_HEAR_DIST
            double distFactor = Math.max(0.0, 1.0 - dist / MAX_HEAR_DIST);
            double atten = distFactor * distFactor;

            // Pan: -1 (full left) to +1 (full right)
            double pan;
            if (dist < 1e-9) {
                pan = 0.0; // centered when at same position
            } else {
                pan = Math.max(-1.0, Math.min(1.0, dx / dist));
            }

            // Equal-power panning
            double pn = (pan + 1.0) / 2.0; // 0..1, 0=left, 1=right
            double leftGain = Math.cos(pn * Math.PI / 2.0);
            double rightGain = Math.sin(pn * Math.PI / 2.0);

            double gainL = atten * leftGain;
            double gainR = atten * rightGain;

            int framesToMix = Math.min(c.clip.length, blockFrames);
            for (int i = 0; i < framesToMix; i++) {
                float sample = c.clip[i];
                output[2 * i] += (float)(sample * gainL);
                output[2 * i + 1] += (float)(sample * gainR);
            }
        }

        // Soft clamping to avoid clipping, preserving waveform shape
        float peak = 0f;
        for (float s : output) {
            float abs = Math.abs(s);
            if (abs > peak) peak = abs;
        }
        if (peak > 0.99f) {
            float scale = 0.99f / peak;
            for (int i = 0; i < output.length; i++) {
                output[i] *= scale;
            }
        }

        return new NativeAudio.Clip(output, RATE, 2);
    }

    /**
     * Convenience: mix using the terrarium's current state with default listener position.
     */
    public NativeAudio.Clip mix() {
        return mix(SoundTerrarium.WIDTH / 2.0, SoundTerrarium.HEIGHT / 2.0);
    }
}
