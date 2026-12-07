package capabilities;

/**
 * Joins two audio sample arrays with an optional linear crossfade.
 * <p>
 * Three overlap modes:
 * <ul>
 *   <li>{@code 0} – simple concatenation</li>
 *   <li>{@code 1} – average the single overlapping sample</li>
 *   <li>{@code >1} – linear crossfade where the gain of {@code a} goes from 1 to 0
 *       and the gain of {@code b} goes from 0 to 1 over the overlap region
 *       (endpoints 0 and 1 inclusive)</li>
 * </ul>
 * The output length is capped at 1_048_576 (2²⁰).  All input samples are
 * validated to be finite; the caller's arrays are never modified.
 */
public final class SoundCrossfade {

    /** Maximum allowed output length. */
    private static final int MAX_OUT = 1_048_576;

    private SoundCrossfade() {
        // prevent instantiation
    }

    /**
     * Joins {@code a} and {@code b} with the given {@code overlap}.
     *
     * @param a       first audio array (non‑null, all values finite)
     * @param b       second audio array (non‑null, all values finite)
     * @param overlap number of overlapping samples; 0 = concatenate,
     *                1 = average, &gt;1 = linear crossfade
     * @return joined array, length ≤ 1_048_576
     * @throws IllegalArgumentException if either array is null, overlap is
     *         negative, overlap exceeds either array length, or any sample
     *         is NaN or infinite
     */
    public static double[] join(double[] a, double[] b, int overlap) {
        // --- null check ---
        if (a == null || b == null) {
            throw new IllegalArgumentException("Input arrays must not be null");
        }

        // --- overlap validation ---
        if (overlap < 0) {
            throw new IllegalArgumentException(
                "Overlap must be non-negative, got " + overlap);
        }
        if (overlap > a.length || overlap > b.length) {
            throw new IllegalArgumentException(
                "Overlap (" + overlap + ") exceeds array length"
                + " (a.length=" + a.length + ", b.length=" + b.length + ")");
        }

        // --- finite check (preserve caller inputs) ---
        for (int i = 0; i < a.length; i++) {
            if (!Double.isFinite(a[i])) {
                throw new IllegalArgumentException(
                    "Non-finite value at a[" + i + "]");
            }
        }
        for (int i = 0; i < b.length; i++) {
            if (!Double.isFinite(b[i])) {
                throw new IllegalArgumentException(
                    "Non-finite value at b[" + i + "]");
            }
        }

        // --- output length, capped at MAX_OUT ---
        int outLen = a.length + b.length - overlap;
        if (outLen > MAX_OUT) {
            outLen = MAX_OUT;
        }

        double[] result = new double[outLen];
        if (outLen == 0) {
            return result;                     // nothing to fill
        }

        if (overlap == 0) {
            // ---- concatenation ----
            int copyA = Math.min(a.length, outLen);
            System.arraycopy(a, 0, result, 0, copyA);
            int remaining = outLen - copyA;
            if (remaining > 0) {
                System.arraycopy(b, 0, result, copyA,
                                 Math.min(b.length, remaining));
            }
        } else if (overlap == 1) {
            // ---- average the single overlapping sample ----
            int nonOverlapA = a.length - 1;    // samples before the overlap
            int copyA = Math.min(nonOverlapA, outLen);
            System.arraycopy(a, 0, result, 0, copyA);
            int pos = copyA;
            if (pos < outLen) {
                result[pos] = (a[nonOverlapA] + b[0]) / 2.0;
                pos++;
                int remaining = outLen - pos;
                if (remaining > 0) {
                    System.arraycopy(b, 1, result, pos,
                                     Math.min(b.length - 1, remaining));
                }
            }
        } else {
            /*
             * Linear crossfade over 'overlap' samples.
             *
             * gainA = 1 - i/(overlap-1)   (1 → 0)
             * gainB =     i/(overlap-1)   (0 → 1)
             *
             * This ensures that at the first overlapping sample the output
             * equals a[] and at the last it equals b[] (endpoints inclusive).
             */
            int nonOverlapA = a.length - overlap;
            int copyA = Math.min(nonOverlapA, outLen);
            System.arraycopy(a, 0, result, 0, copyA);
            int pos = copyA;

            if (pos < outLen) {
                int blendLen = Math.min(overlap, outLen - pos);
                double invDenom = 1.0 / (overlap - 1);   // precomputed scale
                for (int i = 0; i < blendLen; i++) {
                    double gainB = i * invDenom;
                    double gainA = 1.0 - gainB;
                    result[pos + i] =
                        a[nonOverlapA + i] * gainA + b[i] * gainB;
                }
                pos += blendLen;

                // copy any remaining non‑overlapping tail of b
                int remaining = outLen - pos;
                if (remaining > 0) {
                    System.arraycopy(b, blendLen, result, pos,
                                     Math.min(b.length - blendLen, remaining));
                }
            }
        }

        return result;
    }
}
