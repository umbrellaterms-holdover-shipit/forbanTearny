package capabilities;

/**
 * Circular sample playback utility.
 * <p>
 * Provides a single static method {@link #repeat(double[], int, int)} that
 * extracts a contiguous segment of a given length from a circularly repeated
 * input array, starting at a position determined by {@link Math#floorMod}.
 * <p>
 * <b>Validation rules</b> (enforced in order):
 * <ol>
 *   <li>{@code length} must be in {@code [0, 1048576]}.
 *   <li>{@code x} must not be {@code null}.
 *   <li>If {@code x} is empty, {@code length} must be {@code 0}.
 * </ol>
 * The caller's input array is never modified.
 */
public final class SoundLoop {

    // Utility class – no instances.
    private SoundLoop() {
    }

    /**
     * Circularly repeat the input array {@code x} to produce an output of
     * exactly {@code length} samples.
     *
     * @param x      sample array; must not be {@code null}; may be empty only
     *               when {@code length == 0}
     * @param offset start position in the circular buffer (wrapped using
     *               {@code floorMod})
     * @param length number of output samples; must be in {@code [0, 1048576]}
     * @return a new {@code double[]} of length {@code length} containing the
     *         repeated samples
     * @throws NullPointerException     if {@code x} is {@code null}
     * @throws IllegalArgumentException if {@code length} is out of range, or if
     *                                  {@code x} is empty and {@code length != 0}
     */
    public static double[] repeat(double[] x, int offset, int length) {
        // 1. Validate length bounds.
        if (length < 0 || length > 1048576) {
            throw new IllegalArgumentException(
                    "length must be in [0, 1048576], got " + length);
        }

        // 2. Null check (natural NPE is acceptable but we give a clear message).
        if (x == null) {
            throw new NullPointerException("input array x must not be null");
        }

        // 3. Empty input is only allowed when the requested length is zero.
        if (x.length == 0 && length != 0) {
            throw new IllegalArgumentException(
                    "empty input array is only permitted for length == 0");
        }

        // 4. Trivial case: zero-length output.
        if (length == 0) {
            return new double[0];
        }

        // 5. Compute the effective start index using floorMod (handles negative
        //    offsets correctly, always yields a value in [0, n-1]).
        final int n = x.length;
        final int start = Math.floorMod(offset, n);

        // 6. Fill the result array by circular indexing.
        final double[] result = new double[length];
        for (int i = 0; i < length; i++) {
            result[i] = x[(start + i) % n];
        }
        return result;
    }
}
