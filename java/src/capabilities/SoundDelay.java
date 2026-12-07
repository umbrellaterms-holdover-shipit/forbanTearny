package capabilities;

/**
 * Utility class for generating additive linear echoes on a signal.
 * <p>
 * The echo algorithm sums the original signal with delayed, attenuated copies.
 * The k-th echo is scaled by gain^k and delayed by k * delay samples.
 * </p>
 * <p>
 * Validation is performed eagerly on all inputs. Non-finite values in the
 * input array or gain parameter are rejected. The caller's input array is
 * never modified.
 * </p>
 */
public final class SoundDelay {

    /**
     * Applies additive linear echoes to the input signal.
     *
     * @param x       the input signal array (must not be null, all elements must be finite)
     * @param delay   the delay between echoes in samples (must be &gt; 0)
     * @param gain    the gain factor for each echo (must be finite and satisfy |gain| &lt;= 1)
     * @param repeats the number of echoes (must be in [0, 32])
     * @return the resulting signal array of length x.length + delay * repeats
     * @throws IllegalArgumentException if any validation constraint is violated
     */
    public static double[] echo(double[] x, int delay, double gain, int repeats) {
        // --- Validation ---
        // Input array must not be null
        if (x == null) {
            throw new IllegalArgumentException("Input array x must not be null");
        }

        // Delay must be strictly positive
        if (delay <= 0) {
            throw new IllegalArgumentException("Delay must be positive, got " + delay);
        }

        // Gain must be finite and within the allowed range
        if (!Double.isFinite(gain)) {
            throw new IllegalArgumentException("Gain must be finite, got " + gain);
        }
        if (Math.abs(gain) > 1.0) {
            throw new IllegalArgumentException("Gain must satisfy |gain| <= 1, got " + gain);
        }

        // Repeats must be in the valid range
        if (repeats < 0 || repeats > 32) {
            throw new IllegalArgumentException("Repeats must be in [0, 32], got " + repeats);
        }

        int n = x.length;

        // Validate that all input samples are finite
        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(x[i])) {
                throw new IllegalArgumentException(
                        "Input sample at index " + i + " is not finite: " + x[i]);
            }
        }

        // Empty input returns empty output
        if (n == 0) {
            return new double[0];
        }

        // Compute output length, guarding against integer overflow
        long outLenLong = (long) n + (long) delay * repeats;
        if (outLenLong > 1048576) {
            throw new IllegalArgumentException(
                    "Output length " + outLenLong + " exceeds maximum allowed 1048576");
        }
        int outLen = (int) outLenLong;

        // --- Echo generation ---
        // Overlap-add approach: for each input sample, add its contribution to
        // all relevant output positions. This avoids bounds checks in the inner
        // loop and is straightforward to verify.
        double[] y = new double[outLen];

        for (int i = 0; i < n; i++) {
            double sample = x[i];
            double currentGain = 1.0; // gain^0

            for (int k = 0; k <= repeats; k++) {
                int outIdx = i + k * delay;
                y[outIdx] += sample * currentGain;
                currentGain *= gain; // update to gain^(k+1) for next iteration
            }
        }

        return y;
    }
}