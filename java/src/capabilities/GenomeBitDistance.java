package capabilities;

/**
 * Bitwise Hamming distance for byte arrays with zero-padded tails.
 * <p>
 * Both methods treat missing bytes (when arrays differ in length) as zero,
 * so the distance counts bits set in the longer array's extra bytes.
 * Input arrays are never modified.
 * <p>
 * Design notes:
 * <ul>
 *   <li>Uses {@link Integer#bitCount} (Java 17) for efficient population count.</li>
 *   <li>Normalized form divides by 8 × max length; returns 0 when both arrays empty.</li>
 *   <li>No explicit null check – natural NullPointerException preserves caller contract.</li>
 * </ul>
 */
public final class GenomeBitDistance {

    /** Utility class – no instances. */
    private GenomeBitDistance() {
    }

    /**
     * Bitwise Hamming distance between two byte arrays.
     * <p>
     * Iterates over the longer array; for each index, XORs the byte from each array
     * (or zero if the array is exhausted) and counts the set bits.
     *
     * @param a first byte array (not null)
     * @param b second byte array (not null)
     * @return number of differing bits
     */
    public static long distance(byte[] a, byte[] b) {
        // Preserve caller inputs – no modification.
        final int maxLen = Math.max(a.length, b.length);
        long dist = 0L;
        for (int i = 0; i < maxLen; i++) {
            // Zero-pad the shorter array.
            final byte ba = i < a.length ? a[i] : 0;
            final byte bb = i < b.length ? b[i] : 0;
            // XOR gives differing bits; mask to unsigned byte.
            final int xor = (ba ^ bb) & 0xFF;
            // Integer.bitCount is efficient and available since Java 17.
            dist += Integer.bitCount(xor);
        }
        return dist;
    }

    /**
     * Normalized bitwise Hamming distance.
     * <p>
     * Returns {@code distance(a, b) / (8.0 * max(a.length, b.length))}.
     * If both arrays are empty, returns 0.0 (the division would be undefined).
     *
     * @param a first byte array (not null)
     * @param b second byte array (not null)
     * @return normalized distance in [0, 1]
     */
    public static double normalized(byte[] a, byte[] b) {
        final long dist = distance(a, b);
        final int maxLen = Math.max(a.length, b.length);
        // Both empty → zero denominator → return 0.0 as specified.
        if (maxLen == 0) {
            return 0.0;
        }
        // Denominator is finite for all possible int lengths.
        return dist / (8.0 * maxLen);
    }
}
