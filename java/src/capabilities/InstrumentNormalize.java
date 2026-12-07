package capabilities;

/** Resonance clip gain: normalize waveform peak amplitude.
 *  <p>Scales the input array so that its maximum absolute value equals the
 *  specified {@code peak} (0…1).  A silent input (all zeros) remains silent.
 *  The input array is not modified.</p>
 *
 *  <p>Contract:</p>
 *  <ul>
 *   <li>{@code x} must contain only finite values (no NaN or Inf).</li>
 *   <li>{@code peak} must be finite and in [0,1].</li>
 *   <li>Output preserves sign: {@code out[i] = x[i] * (peak / maxAbs)}.</li>
 *  </ul>
 */
public final class InstrumentNormalize {

    /** Normalize {@code x} to a target peak amplitude.
     *  @param x     input waveform (not modified)
     *  @param peak  desired peak amplitude, 0…1 inclusive
     *  @return new double array with peak amplitude {@code peak}
     *          (or all zeros if input is silent)
     */
    public static double[] scale(double[] x, double peak) {
        // Find maximum absolute value in the input.
        double maxAbs = 0.0;
        for (double sample : x) {
            double abs = Math.abs(sample);
            if (abs > maxAbs) {
                maxAbs = abs;
            }
        }

        // If the input is silent or the target peak is zero, return silence.
        if (maxAbs == 0.0 || peak == 0.0) {
            return new double[x.length];
        }

        // Compute scale factor and apply.
        double factor = peak / maxAbs;
        double[] result = new double[x.length];
        for (int i = 0; i < x.length; i++) {
            result[i] = x[i] * factor;
        }
        return result;
    }

    // No instantiation.
    private InstrumentNormalize() {}
}