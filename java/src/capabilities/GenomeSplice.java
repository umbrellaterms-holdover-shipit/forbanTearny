package capabilities;

/**
 * Provides a static method to splice byte arrays: replace a half-open range
 * with a replacement array, with bounds validation and a 16 MiB result cap.
 *
 * <p>Design notes:
 * <ul>
 *   <li>Null {@code x} throws {@link NullPointerException} (standard array behaviour).</li>
 *   <li>Null {@code replacement} is treated as an empty array – this avoids forcing
 *       callers to check for null when they intend deletion.</li>
 *   <li>Bounds are validated with {@link IndexOutOfBoundsException} to mirror
 *       Java's array indexing conventions.</li>
 *   <li>Result length is computed using {@code long} arithmetic to avoid overflow
 *       before the cap check.</li>
 *   <li>The 16 MiB cap is enforced by throwing {@link IllegalArgumentException}.</li>
 * </ul>
 */
public final class GenomeSplice {

    /** Maximum allowed result length (16 MiB). */
    private static final int MAX_LENGTH = 16 * 1024 * 1024; // 16,777,216

    /**
     * Replaces the half-open range {@code [from, to)} in {@code x} with
     * {@code replacement}.
     *
     * @param x           the original byte array (must not be null)
     * @param from        start index of the range to replace (inclusive)
     * @param to          end index of the range to replace (exclusive)
     * @param replacement the replacement byte array (may be null, treated as empty)
     * @return a new byte array with the replacement applied
     * @throws NullPointerException     if {@code x} is null
     * @throws IndexOutOfBoundsException if {@code from} or {@code to} are out of bounds
     *                                   or {@code from > to}
     * @throws IllegalArgumentException if the resulting array would exceed
     *                                   {@value #MAX_LENGTH} bytes
     */
    public static byte[] splice(byte[] x, int from, int to, byte[] replacement) {
        // Null check for x (standard Java behaviour)
        if (x == null) {
            throw new NullPointerException("x must not be null");
        }

        // Treat null replacement as empty array – simplifies deletion use cases.
        byte[] rep = (replacement != null) ? replacement : new byte[0];

        // Validate bounds: from and to must be within [0, x.length] and from <= to.
        if (from < 0 || from > x.length) {
            throw new IndexOutOfBoundsException(
                "from (" + from + ") must be >= 0 and <= x.length (" + x.length + ")");
        }
        if (to < 0 || to > x.length) {
            throw new IndexOutOfBoundsException(
                "to (" + to + ") must be >= 0 and <= x.length (" + x.length + ")");
        }
        if (from > to) {
            throw new IndexOutOfBoundsException(
                "from (" + from + ") must not be greater than to (" + to + ")");
        }

        // Compute new length using long to avoid overflow before cap check.
        int originalLength = x.length;
        int replaceLength = rep.length;
        int rangeLength = to - from;
        long newLengthLong = (long) originalLength - rangeLength + replaceLength;

        if (newLengthLong > MAX_LENGTH) {
            throw new IllegalArgumentException(
                "Result length " + newLengthLong + " exceeds maximum " + MAX_LENGTH);
        }
        int newLength = (int) newLengthLong; // safe cast due to check above

        // Allocate result array.
        byte[] result = new byte[newLength];

        // Copy first part: x[0..from-1] -> result[0..from-1]
        System.arraycopy(x, 0, result, 0, from);

        // Copy replacement: rep[0..rep.length-1] -> result[from..from+rep.length-1]
        System.arraycopy(rep, 0, result, from, replaceLength);

        // Copy remaining part: x[to..x.length-1] -> result[from+rep.length..]
        int remainingStart = from + replaceLength;
        int remainingLength = originalLength - to;
        System.arraycopy(x, to, result, remainingStart, remainingLength);

        return result;
    }
}
