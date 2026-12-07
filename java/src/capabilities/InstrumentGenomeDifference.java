package capabilities;

/**
 * Utility to compute ascending indices where two byte arrays differ,
 * or one parent lacks a byte at that index.  Returns at most {@code limit}
 * differences (0..65536).  Neither input is mutated.
 *
 * Design note: the "limit" parameter bounds the number of output indices,
 * not the index range.  This allows callers to retrieve the first N
 * differences for a genome diff viewer without scanning the entire genome.
 */
public final class InstrumentGenomeDifference {

    // utility class, no instances
    private InstrumentGenomeDifference() {}

    /**
     * Returns an array of indices (in ascending order) where {@code a} and
     * {@code b} differ, up to a maximum of {@code limit} entries.
     * <p>
     * An index is considered different if:
     * <ul>
     *   <li>both arrays have a byte at that index and the bytes differ, or
     *   <li>one array has a byte and the other does not (the shorter array
     *       "lacks" a byte at that index).
     * </ul>
     *
     * @param a first byte array (non-null)
     * @param b second byte array (non-null)
     * @param limit maximum number of indices to return (0..65536)
     * @return ascending int[] of differing indices, length &le; limit
     */
    public static int[] changed(byte[] a, byte[] b, int limit) {
        // If limit is zero, no differences can be reported.
        if (limit <= 0) {
            return new int[0];
        }

        // Max index we need to examine: at least one array has a byte.
        final int maxLen = Math.max(a.length, b.length);

        // Collect differences up to limit.  Use a small initial capacity
        // to avoid resizing for the common case of few differences.
        final int[] result = new int[Math.min(limit, maxLen)];
        int count = 0;

        for (int i = 0; i < maxLen && count < limit; i++) {
            final boolean aHas = i < a.length;
            final boolean bHas = i < b.length;

            // Difference if one lacks a byte or bytes differ.
            if (aHas != bHas || (aHas && a[i] != b[i])) {
                result[count++] = i;
            }
        }

        // Trim the array to actual count if less than limit.
        if (count == result.length) {
            return result;
        } else {
            final int[] trimmed = new int[count];
            System.arraycopy(result, 0, trimmed, 0, count);
            return trimmed;
        }
    }
}