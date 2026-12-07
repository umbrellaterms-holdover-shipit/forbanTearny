package capabilities;

/**
 * Implements a noise gate for audio/instrument waveforms.
 * <p>
 * For each sample, if its absolute value is at least the threshold,
 * the sample passes through unchanged. Additionally, the next {@code hold}
 * samples after the most recent above-threshold sample are also passed
 * through (the gate remains open). All other samples are set to zero.
 * <p>
 * The input array is not mutated.
 */
public final class InstrumentNoiseGate {

    /**
     * Applies a noise gate to the input signal.
     *
     * @param x         the input samples, not null
     * @param threshold positive finite threshold
     * @param hold      number of samples to keep after the last trigger (nonnegative)
     * @return a new double array of the same length as {@code x}
     * @throws IllegalArgumentException if threshold is not positive finite or hold is negative
     * @throws NullPointerException     if x is null
     */
    public static double[] gate(double[] x, double threshold, int hold) {
        // Validate inputs
        if (x == null) {
            throw new NullPointerException("x must not be null");
        }
        if (!Double.isFinite(threshold) || threshold <= 0.0) {
            throw new IllegalArgumentException("threshold must be positive finite");
        }
        if (hold < 0) {
            throw new IllegalArgumentException("hold must be nonnegative");
        }

        double[] result = new double[x.length];
        int holdRemaining = 0; // number of samples still to pass after the last trigger

        for (int i = 0; i < x.length; i++) {
            double sample = x[i];
            if (Math.abs(sample) >= threshold) {
                // Trigger: output the sample and reset the hold counter
                result[i] = sample;
                holdRemaining = hold;
            } else if (holdRemaining > 0) {
                // Within the hold period: output the sample
                result[i] = sample;
                holdRemaining--;
            } else {
                // Gate closed: output zero
                result[i] = 0.0;
            }
        }

        return result;
    }
}
