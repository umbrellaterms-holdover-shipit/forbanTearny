package capabilities;

/**
 * Applies linear attack and release amplitude envelopes to a signal.
 * 
 * <p>The attack and release fades are inclusive linear ramps. If the fade length
 * is zero, no fade is applied. If the fade length is one sample, the multiplier
 * for that sample is zero. Overlapping attack and release regions are multiplied.
 * 
 * <p>Input validation: x must not be null, all samples must be finite, attack
 * and release must be non-negative and not exceed the array length.
 */
public final class SoundEnvelope {
    private SoundEnvelope() {
        // Prevent instantiation
    }

    /**
     * Applies the envelope to a copy of the input array.
     *
     * @param x       the input signal, not null, all elements finite
     * @param attack  number of samples for linear attack fade (0 disables)
     * @param release number of samples for linear release fade (0 disables)
     * @return a new array with the envelope applied
     * @throws IllegalArgumentException if any validation fails
     */
    public static double[] apply(double[] x, int attack, int release) {
        // Validate x not null
        if (x == null) {
            throw new IllegalArgumentException("x must not be null");
        }
        int n = x.length;
        // Validate attack and release non-negative
        if (attack < 0 || release < 0) {
            throw new IllegalArgumentException("attack and release must be non-negative");
        }
        // Validate lengths: attack and release must not exceed array length
        if (attack > n || release > n) {
            throw new IllegalArgumentException("attack and release must not exceed array length");
        }
        // If array is empty, attack and release must be zero
        if (n == 0 && (attack > 0 || release > 0)) {
            throw new IllegalArgumentException("cannot apply fade to empty array");
        }
        // Validate all samples are finite
        for (double sample : x) {
            if (!Double.isFinite(sample)) {
                throw new IllegalArgumentException("all samples must be finite");
            }
        }
        // Create result array (preserves original x)
        double[] result = new double[n];
        // Apply envelope to each sample
        for (int i = 0; i < n; i++) {
            double mult = 1.0;
            // Attack fade: linear ramp from 0 to 1 over attack samples inclusive
            if (attack > 0 && i < attack) {
                if (attack == 1) {
                    // One-sample fade is zero (spec requirement)
                    mult = 0.0;
                } else {
                    mult = (double) i / (attack - 1);
                }
            }
            // Release fade: linear ramp from 1 to 0 over release samples inclusive
            if (release > 0 && i >= n - release) {
                double relMult;
                if (release == 1) {
                    relMult = 0.0;
                } else {
                    relMult = (double) (n - 1 - i) / (release - 1);
                }
                mult *= relMult;
            }
            result[i] = x[i] * mult;
        }
        return result;
    }
}