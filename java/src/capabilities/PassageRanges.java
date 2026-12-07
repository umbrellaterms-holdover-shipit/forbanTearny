package capabilities;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Utility to merge half-open intervals [start, end) that are overlapping or
 * separated by at most {@code gap}. Input intervals must be non‑empty,
 * non‑negative, and unsorted. The output is sorted by start, and merged
 * intervals are non‑overlapping beyond the given gap.
 *
 * <p>All public parameters are validated: {@code gap >= 0}, each range
 * must have length 2, {@code start >= 0}, {@code end >= 0}, and
 * {@code start < end}. Null inputs cause {@link NullPointerException}.
 */
public final class PassageRanges {

    private PassageRanges() {
        // utility class
    }

    /**
     * Merges overlapping or gap‑adjacent ranges.
     *
     * @param ranges array of half‑open intervals [start, end)
     * @param gap    maximum allowed separation between intervals to merge (>= 0)
     * @return merged intervals, sorted by start
     * @throws NullPointerException     if {@code ranges} is null or any element is null
     * @throws IllegalArgumentException if {@code gap < 0} or any range is invalid
     */
    public static int[][] merge(int[][] ranges, int gap) {
        // Validate gap
        if (gap < 0) {
            throw new IllegalArgumentException("gap must be >= 0, got " + gap);
        }

        // Defensive copy to preserve caller input
        int n = ranges.length;
        int[][] sorted = new int[n][];
        for (int i = 0; i < n; i++) {
            int[] range = ranges[i];
            if (range == null) {
                throw new NullPointerException("range at index " + i + " is null");
            }
            if (range.length != 2) {
                throw new IllegalArgumentException(
                        "range must have length 2, got " + range.length + " at index " + i);
            }
            int start = range[0];
            int end = range[1];
            if (start < 0 || end < 0) {
                throw new IllegalArgumentException(
                        "range bounds must be non‑negative, got [" + start + ", " + end + "]");
            }
            if (start >= end) {
                throw new IllegalArgumentException(
                        "range must be non‑empty (start < end), got [" + start + ", " + end + "]");
            }
            sorted[i] = new int[]{start, end};
        }

        // Sort by start, then end (stable for deterministic merging)
        Arrays.sort(sorted, Comparator.comparingInt((int[] a) -> a[0]).thenComparingInt(a -> a[1]));

        List<int[]> merged = new ArrayList<>();
        for (int[] range : sorted) {
            int start = range[0];
            int end = range[1];

            if (merged.isEmpty()) {
                merged.add(new int[]{start, end});
                continue;
            }

            int[] last = merged.get(merged.size() - 1);
            int lastStart = last[0];
            int lastEnd = last[1];

            // Overflow‑safe check: lastEnd + gap >= start ?
            // Use long to avoid overflow when adding gap to lastEnd.
            // Since start is non‑negative, the comparison is safe.
            if ((long) lastEnd + gap >= start) {
                // Merge: extend end if needed
                if (end > lastEnd) {
                    last[1] = end;
                }
            } else {
                merged.add(new int[]{start, end});
            }
        }

        return merged.toArray(new int[0][]);
    }
}