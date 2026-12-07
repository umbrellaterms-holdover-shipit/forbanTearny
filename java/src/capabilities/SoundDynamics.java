package capabilities;

/**
 * Sound dynamics processing utilities.
 * <p>
 * This class provides static methods for audio dynamics processing,
 * currently supporting hard-knee compression.
 */
public final class SoundDynamics {

    private SoundDynamics() {
        // utility class
    }

    /**
     * Symmetric static hard-knee compressor.
     * <p>
     * For each sample {@code x[i]}, the output is:
     * <ul>
     *   <li>If {@code |x[i]| <= threshold}: output is {@code x[i]} unchanged.</li>
     *   <li>If {@code |x[i]| > threshold}: output is
     *       {@code sign(x[i]) * (threshold + (|x[i]| - threshold) / ratio)}.</li>
     * </ul>
     * <p>
     * The operation is applied sample-by-sample to a copy of the input array;
     * the original array is not modified.
     *
     * @param x         input signal samples, must be all finite
     * @param threshold positive threshold (must be finite and > 0)
     * @param ratio     compression ratio (must be finite and >= 1)
     * @return a new double array containing the compressed signal
     * @throws IllegalArgumentException if any argument is invalid
     * @throws NullPointerException     if {@code x} is null
     */
    public static double[] compress(double[] x, double threshold, double ratio) {
        // Validate threshold
        if (!Double.isFinite(threshold) || threshold <= 0.0) {
            throw new IllegalArgumentException(
                "threshold must be finite and positive, got: " + threshold);
        }
        // Validate ratio
        if (!Double.isFinite(ratio) || ratio < 1.0) {
            throw new IllegalArgumentException(
                "ratio must be finite and >= 1, got: " + ratio);
        }
        // Validate input array
        if (x == null) {
            throw new NullPointerException("x must not be null");
        }
        // Check each sample for finiteness
        for (double sample : x) {
            if (!Double.isFinite(sample)) {
                throw new IllegalArgumentException(
                    "all samples must be finite, got: " + sample);
            }
        }

        // Allocate result array (copy semantics preserve caller's array)
        double[] result = new double[x.length];

        // Process each sample
        for (int i = 0; i < x.length; i++) {
            double sample = x[i];
            double magnitude = Math.abs(sample);
            if (magnitude <= threshold) {
                result[i] = sample;
            } else {
                double compressedMag = threshold + (magnitude - threshold) / ratio;
                // Apply sign; treat -0.0 as positive sign (consistent with >= 0)
                result[i] = (sample >= 0.0) ? compressedMag : -compressedMag;
            }
        }

        return result;
    }
}
