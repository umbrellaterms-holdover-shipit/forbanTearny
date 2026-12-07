package capabilities;

import java.util.ArrayList;
import java.util.List;

/**
 * Corpus evidence coverage meter.
 * <p>
 * Computes the fraction of a text of given length that is covered by the union
 * of valid half-open ranges [start, end).  The implementation is overflow-safe
 * (uses long arithmetic), does not mutate the input, and returns 0.0 for a
 * length of zero.
 * </p>
 */
public final class InstrumentEvidenceCoverage {

    /**
     * Returns the fraction of text covered by the union of the given ranges.
     *
     * @param length non-negative length of the text; if zero the result is 0.0
     * @param ranges array of half-open intervals, each represented as an int[2]
     *               containing start and end.  The array and its subarrays are
     *               not modified.  Ranges are clamped to [0, length] and empty
     *               or inverted ranges are ignored.
     * @return covered length divided by {@code length} as a double, or 0.0 if
     *         {@code length} is zero
     */
    public static double fraction(int length, int[][] ranges) {
        // Trivial case: no text to cover.
        if (length == 0) {
            return 0.0;
        }

        // No ranges means no coverage.
        if (ranges == null || ranges.length == 0) {
            return 0.0;
        }

        // Collect valid intervals, clamping to [0, length] and using long
        // to avoid overflow during merging.
        List<long[]> intervals = new ArrayList<>();
        for (int[] range : ranges) {
            if (range == null || range.length < 2) {
                continue;
            }
            long start = Math.max(0, Math.min(length, range[0]));
            long end   = Math.max(0, Math.min(length, range[1]));
            if (start < end) {
                intervals.add(new long[]{start, end});
            }
        }

        if (intervals.isEmpty()) {
            return 0.0;
        }

        // Sort by start (and implicitly by end, though not needed for merging).
        intervals.sort((a, b) -> Long.compare(a[0], b[0]));

        // Merge overlapping or adjacent intervals and sum their lengths.
        long total = 0L;
        long curStart = intervals.get(0)[0];
        long curEnd   = intervals.get(0)[1];

        for (int i = 1; i < intervals.size(); i++) {
            long[] iv = intervals.get(i);
            long s = iv[0];
            long e = iv[1];
            if (s <= curEnd) {               // overlap or adjacency
                if (e > curEnd) {
                    curEnd = e;
                }
            } else {
                total += curEnd - curStart;  // flush current merged interval
                curStart = s;
                curEnd   = e;
            }
        }
        total += curEnd - curStart;           // last interval

        return (double) total / length;
    }
}
