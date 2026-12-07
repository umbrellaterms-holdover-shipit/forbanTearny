package capabilities;

import java.util.*;

/**
 * Aggregates directed endpoint pairs from an edge list into a sorted count matrix.
 * Input is not mutated. Nodes are assumed non-negative integers.
 */
public final class InstrumentEdgeWeights {

    private InstrumentEdgeWeights() {
        // utility class
    }

    /**
     * Given an array of directed edges (each an int[2] of [from, to]),
     * returns an int[][] with rows [from, to, count] for every distinct
     * directed pair that appears in the input, sorted lexicographically
     * by from then to.
     *
     * @param edges non-null, each element length >= 2; nodes must be non-negative
     * @return count matrix, never null; empty input yields int[0][3]
     */
    public static int[][] counts(int[][] edges) {
        // Map from combined key (from << 32 | to) to count
        Map<Long, Integer> map = new HashMap<>();

        for (int[] edge : edges) {
            int from = edge[0];
            int to = edge[1];
            long key = ((long) from << 32) | (to & 0xFFFFFFFFL);
            map.merge(key, 1, Integer::sum);
        }

        int size = map.size();
        int[][] result = new int[size][3];
        int idx = 0;
        for (Map.Entry<Long, Integer> entry : map.entrySet()) {
            long key = entry.getKey();
            int from = (int) (key >> 32);
            int to = (int) key; // lower 32 bits
            int count = entry.getValue();
            result[idx][0] = from;
            result[idx][1] = to;
            result[idx][2] = count;
            idx++;
        }

        // Lexicographic sort by from, then to
        Arrays.sort(result, (a, b) -> {
            if (a[0] != b[0]) {
                return Integer.compare(a[0], b[0]);
            }
            return Integer.compare(a[1], b[1]);
        });

        return result;
    }
}