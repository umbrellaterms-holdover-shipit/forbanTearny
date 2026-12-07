package capabilities;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Ranks vectors by novelty: descending Euclidean distance to the nearest
 * archive vector, with ties broken by ascending original index.
 *
 * <p>All numeric inputs must be finite. All vectors must have the same
 * dimension. An empty archive causes all vectors to tie.
 */
public final class PlayNoveltyArchive {

    private PlayNoveltyArchive() {
        // utility class
    }

    /**
     * Returns the indices of the {@code k} most novel vectors.
     *
     * @param vectors  matrix of query vectors, shape (n, d)
     * @param archive  matrix of archive vectors, shape (m, d)
     * @param k        number of indices to return, 0 ≤ k ≤ n
     * @return array of length {@code k} containing the indices of the
     *         top-{@code k} vectors sorted by descending distance to the
     *         nearest archive vector (ties by ascending index)
     * @throws IllegalArgumentException if any vector is null, dimensions
     *         differ, or any element is NaN or infinite
     */
    public static int[] rank(double[][] vectors, double[][] archive, int k) {
        // ----- null checks -----
        if (vectors == null) {
            throw new IllegalArgumentException("vectors must not be null");
        }
        if (archive == null) {
            throw new IllegalArgumentException("archive must not be null");
        }

        final int n = vectors.length;
        // k range validation (spec says 0..n, but we enforce)
        if (k < 0 || k > n) {
            throw new IllegalArgumentException(
                    "k must be in [0, " + n + "] but got " + k);
        }

        // ----- dimension and finiteness validation -----
        // Determine dimension from first non-null vector (if any)
        int dim = -1;
        for (int i = 0; i < n; i++) {
            double[] v = vectors[i];
            if (v == null) {
                throw new IllegalArgumentException(
                        "vectors[" + i + "] is null");
            }
            if (dim == -1) {
                dim = v.length;
            } else if (v.length != dim) {
                throw new IllegalArgumentException(
                        "vectors[" + i + "] length " + v.length
                        + " != expected " + dim);
            }
            // check finiteness
            for (double d : v) {
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException(
                            "vectors[" + i + "] contains non-finite value: " + d);
                }
            }
        }

        // If no vectors, return empty array (k must be 0 by validation above)
        if (n == 0) {
            return new int[0];
        }

        // Validate archive vectors
        final int m = archive.length;
        for (int j = 0; j < m; j++) {
            double[] a = archive[j];
            if (a == null) {
                throw new IllegalArgumentException(
                        "archive[" + j + "] is null");
            }
            if (a.length != dim) {
                throw new IllegalArgumentException(
                        "archive[" + j + "] length " + a.length
                        + " != expected " + dim);
            }
            for (double d : a) {
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException(
                            "archive[" + j + "] contains non-finite value: " + d);
                }
            }
        }

        // ----- compute distances -----
        // For each query vector, store the minimum squared Euclidean distance
        // to any archive vector.  Using squared distance preserves ordering
        // and avoids unnecessary sqrt.
        double[] minDistSq = new double[n];

        if (m == 0) {
            // Empty archive: all distances are equal (tie).
            Arrays.fill(minDistSq, 0.0);
        } else {
            for (int i = 0; i < n; i++) {
                double[] v = vectors[i];
                double best = Double.POSITIVE_INFINITY;
                for (int j = 0; j < m; j++) {
                    double[] a = archive[j];
                    double sumSq = 0.0;
                    for (int d = 0; d < dim; d++) {
                        double diff = v[d] - a[d];
                        sumSq += diff * diff;
                    }
                    if (sumSq < best) {
                        best = sumSq;
                    }
                }
                minDistSq[i] = best;
            }
        }

        // ----- sort indices by descending distance, tie by ascending index -----
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
        }

        Arrays.sort(idx, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                // descending distance (larger first)
                int cmp = Double.compare(minDistSq[b], minDistSq[a]);
                if (cmp != 0) {
                    return cmp;
                }
                // tie: ascending index
                return Integer.compare(a, b);
            }
        });

        // ----- extract first k indices -----
        int[] result = new int[k];
        for (int i = 0; i < k; i++) {
            result[i] = idx[i];
        }
        return result;
    }
}
