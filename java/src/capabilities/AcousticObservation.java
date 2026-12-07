package capabilities;

import java.util.*;

/**
 * Turns actual audio clips into bounded controller observations and controllable synthesis inputs.
 *
 * <p>Features are normalized finite values with documented units. Silence handling sets gain to zero.
 * Output controls are bounded and compatible with {@link NativeTones.Target}.
 */
public final class AcousticObservation {
    private static final double SILENCE_RMS = 0.01;
    private static final double DEFAULT_FREQUENCY = 220.0;
    private static final double DEFAULT_PAN = 0.5;
    private static final int MAX_PITCH_FRAMES = 4096;
    private static final int MAX_SPECTRUM_FRAMES = 32768;

    /**
     * Observed features from an audio clip.
     *
     * @param rms  root-mean-square amplitude, dimensionless (0–1)
     * @param pitchHz  fundamental frequency in Hertz, or null if unreliable
     * @param spectralCentroidHz  spectral centroid in Hertz, or null if unavailable
     * @param silence  true when RMS is below {@value #SILENCE_RMS}
     */
    public record Features(double rms, Double pitchHz, Double spectralCentroidHz, boolean silence) {}

    /**
     * Synthesis control parameters bounded for {@link NativeTones.Target}.
     *
     * @param frequency  in Hertz (20–12000)
     * @param gain  amplitude (0–1)
     * @param pan  stereo pan (0–1, left to right)
     */
    public record Controls(double frequency, double gain, double pan) {
        public Controls {
            if (!Double.isFinite(frequency)) throw new IllegalArgumentException("frequency must be finite");
            if (!Double.isFinite(gain)) throw new IllegalArgumentException("gain must be finite");
            if (!Double.isFinite(pan)) throw new IllegalArgumentException("pan must be finite");
        }
    }

    /** Combined observation result. */
    public record Observation(Features features, Controls controls) {}

    private AcousticObservation() {}

    /**
     * Observe an audio clip and produce features and synthesis controls.
     *
     * @param clip  the audio clip to analyze
     * @return observation containing features and derived controls
     */
    public static Observation observe(NativeAudio.Clip clip) {
        Objects.requireNonNull(clip);
        int frames = clip.frames();
        int channels = clip.channels();
        float[] samples = clip.samples();

        // ---- Handle empty clip ----
        if (frames == 0) {
            Features emptyFeatures = new Features(0.0, null, null, true);
            Controls emptyControls = new Controls(DEFAULT_FREQUENCY, 0.0, DEFAULT_PAN);
            return new Observation(emptyFeatures, emptyControls);
        }

        // ---- Normalize and clamp samples for nonfinite/out-of-range ----
        float[] safeSamples = new float[samples.length];
        for (int i = 0; i < samples.length; i++) {
            float s = samples[i];
            if (!Float.isFinite(s)) {
                s = 0f;
            } else if (s > 1f) {
                s = 1f;
            } else if (s < -1f) {
                s = -1f;
            }
            safeSamples[i] = s;
        }

        // ---- RMS (overall amplitude) over entire clip ----
        double sumSq = 0;
        for (int i = 0; i < safeSamples.length; i++) {
            sumSq += safeSamples[i] * safeSamples[i];
        }
        double rms = Math.sqrt(sumSq / safeSamples.length);
        boolean silence = rms < SILENCE_RMS;

        // ---- Pitch (fundamental frequency) on bounded window ----
        int pitchWindow = Math.min(frames, MAX_PITCH_FRAMES);
        double[] mono = new double[pitchWindow];
        for (int i = 0; i < pitchWindow; i++) {
            if (channels == 1) {
                mono[i] = safeSamples[i];
            } else {
                mono[i] = (safeSamples[2 * i] + safeSamples[2 * i + 1]) * 0.5;
            }
        }
        NativeSignal.Pitch pitch = NativeSignal.pitch(mono, clip.rate());
        Double pitchHz = pitch.hz();

        // ---- Spectral centroid on bounded window ----
        Double centroidHz = null;
        try {
            int spectrumFrames = Math.min(frames, MAX_SPECTRUM_FRAMES);
            Map<String, Object> spec = NativeSignal.analyze(
                new NativeSignal.Named(clip, "observation"),
                "spectrum",
                new Object[]{0.0, spectrumFrames, "mono", 20000.0}
            );
            @SuppressWarnings("unchecked")
            List<List<Double>> points = (List<List<Double>>) spec.get("spectrum");
            if (points != null && !points.isEmpty()) {
                double sumMag = 0, sumFreqMag = 0;
                for (List<Double> pt : points) {
                    double freq = pt.get(0);
                    double dB = pt.get(1);
                    double mag = Math.pow(10, dB / 20.0);
                    sumMag += mag;
                    sumFreqMag += freq * mag;
                }
                if (sumMag > 0) {
                    centroidHz = sumFreqMag / sumMag;
                }
            }
        } catch (Exception e) {
            // spectral centroid unavailable; leave null
        }

        // ---- Control mapping ----
        double frequency = (pitchHz != null && !silence)
            ? Math.max(20, Math.min(12000, pitchHz))
            : DEFAULT_FREQUENCY;
        double gain = silence ? 0.0 : Math.min(1.0, rms * 10.0);
        double pan = DEFAULT_PAN;
        if (centroidHz != null && !silence) {
            double norm = (centroidHz - 20) / (12000 - 20);
            pan = Math.max(0, Math.min(1, norm));
        }

        Features features = new Features(rms, pitchHz, centroidHz, silence);
        Controls controls = new Controls(frequency, gain, pan);
        return new Observation(features, controls);
    }
}