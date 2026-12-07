package capabilities;

/**
 * Exact overlapping pattern matching in byte arrays using linear-time
 * Knuth–Morris–Pratt.  All public contracts are validated; caller's arrays
 * are never modified.
 *
 * <p>This implementation is self-contained and uses only Java 17 standard
 * library.  No external dependencies.
 */
public final class GenomeMotifs {

    /** Maximum allowed limit value (inclusive). */
    private static final int MAX_LIMIT = 65536;

    /** Private constructor – utility class. */
    private GenomeMotifs() { }

    /**
     * Returns the offsets (0‑based) of every exact occurrence of {@code motif}
     * within {@code genome}, in ascending order, stopping after at most
     * {@code limit} results.  Overlapping matches are reported.
     *
     * @param genome the byte array to search (not null, not modified)
     * @param motif  the non‑empty pattern to find (not null, not modified)
     * @param limit  maximum number of offsets to return, 0 … 65536
     * @return array of match offsets, length ≤ limit
     * @throws NullPointerException     if either array is null
     * @throws IllegalArgumentException if motif is empty or limit is out of range
     */
    public static int[] locate(byte[] genome, byte[] motif, int limit) {
        // ---------- validation ----------
        if (genome == null || motif == null) {
            throw new NullPointerException("genome and motif must not be null");
        }
        if (motif.length == 0) {
            throw new IllegalArgumentException("motif must be non‑empty");
        }
        if (limit < 0 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException(
                "limit must be in [0, " + MAX_LIMIT + "]");
        }

        // ---------- trivial cases ----------
        if (limit == 0 || genome.length == 0 || motif.length > genome.length) {
            return new int[0];
        }

        // ---------- KMP prefix function (failure function) ----------
        // pi[k] = length of the longest proper prefix of motif[0..k]
        //         that is also a suffix of motif[0..k]
        int[] pi = new int[motif.length];
        for (int k = 1; k < motif.length; k++) {
            int j = pi[k - 1];
            while (j > 0 && motif[k] != motif[j]) {
                j = pi[j - 1];
            }
            if (motif[k] == motif[j]) {
                j++;
            }
            pi[k] = j;
        }

        // ---------- search ----------
        // We collect matches in a small int[] that we grow as needed.
        // The final array is trimmed to the actual number of matches.
        int[] matches = new int[Math.min(genome.length, limit)];
        int matchCount = 0;

        int j = 0; // current position in motif
        for (int i = 0; i < genome.length && matchCount < limit; i++) {
            // while mismatch and we can fall back
            while (j > 0 && genome[i] != motif[j]) {
                j = pi[j - 1];
            }
            if (genome[i] == motif[j]) {
                j++;
            }
            if (j == motif.length) {
                // full match found at offset i - motif.length + 1
                int offset = i - motif.length + 1;
                // grow array if needed (should not happen often)
                if (matchCount == matches.length) {
                    int newLen = Math.min(matches.length * 2, limit);
                    int[] bigger = new int[newLen];
                    System.arraycopy(matches, 0, bigger, 0, matchCount);
                    matches = bigger;
                }
                matches[matchCount++] = offset;
                // allow overlapping: set j to length of longest proper prefix
                // that is also suffix of the matched part
                j = pi[j - 1];
            }
        }

        // trim to actual count
        if (matchCount == matches.length) {
            return matches;
        }
        int[] result = new int[matchCount];
        System.arraycopy(matches, 0, result, 0, matchCount);
        return result;
    }
}