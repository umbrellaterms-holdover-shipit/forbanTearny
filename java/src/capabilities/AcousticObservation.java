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

        // ---- RMS (overall amplitude) ----
        double sumSq = 0;
        for (int i = 0; i < samples.length; i++) {
            sumSq += samples[i] * samples[i];
        }
        double rms = Math.sqrt(sumSq / samples.length);
        boolean silence = rms < SILENCE_RMS;

        // ---- Pitch (fundamental frequency) ----
        double[] mono = new double[frames];
        for (int i = 0; i < frames; i++) {
            if (channels == 1) {
                mono[i] = samples[i];
            } else {
                mono[i] = (samples[2 * i] + samples[2 * i + 1]) * 0.5;
            }
        }
        NativeSignal.Pitch pitch = NativeSignal.pitch(mono, clip.rate());
        Double pitchHz = pitch.hz();

        // ---- Spectral centroid ----
        Double centroidHz = null;
        try {
            Map<String, Object> spec = NativeSignal.analyze(
                new NativeSignal.Named(clip, "observation"),
                "spectrum",
                new Object[]{0.0, frames, "mono", 20000.0}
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
