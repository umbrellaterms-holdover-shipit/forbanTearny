package capabilities;

/**
 * Equal-power stereo panning.
 * <p>
 * Design: cos/sin law for constant power.
 * <p>
 * Validation: pan in [-1,1], gain >= 0, all inputs finite, mono non-null.
 * Input array is not modified (new arrays are allocated).
 */
public final class SoundSpatialPan {

    private SoundSpatialPan() {
        // utility class
    }

    /**
     * Apply equal-power pan and gain to a mono signal.
     *
     * @param mono input samples, non-null, all finite
     * @param pan  stereo position in [-1,1] (‑1 = full left, +1 = full right)
     * @param gain overall amplitude gain, >= 0
     * @return double[2][mono.length] where index 0 = left, 1 = right
     * @throws NullPointerException     if mono is null
     * @throws IllegalArgumentException if any input is NaN or infinite,
     *                                  or pan is outside [-1,1],
     *                                  or gain is negative
     */
    public static double[][] pan(double[] mono, double pan, double gain) {
        // Validate mono array
        if (mono == null) {
            throw new NullPointerException("mono array must not be null");
        }
        // Validate pan
        if (!Double.isFinite(pan)) {
            throw new IllegalArgumentException("pan must be finite: " + pan);
        }
        if (pan < -1.0 || pan > 1.0) {
            throw new IllegalArgumentException("pan must be in [-1,1]: " + pan);
        }
        // Validate gain
        if (!Double.isFinite(gain)) {
            throw new IllegalArgumentException("gain must be finite: " + gain);
        }
        if (gain < 0.0) {
            throw new IllegalArgumentException("gain must be >= 0: " + gain);
        }
        // Validate all samples are finite
        for (int i = 0; i < mono.length; i++) {
            if (!Double.isFinite(mono[i])) {
                throw new IllegalArgumentException(
                        "mono sample at index " + i + " is not finite: " + mono[i]);
            }
        }

        // Equal-power panning coefficients
        double angle = (pan + 1.0) * Math.PI / 4.0;
        double leftCoeff = Math.cos(angle);
        double rightCoeff = Math.sin(angle);

        // Allocate output arrays (preserve input)
        double[] left = new double[mono.length];
        double[] right = new double[mono.length];

        // Apply gain and pan
        for (int i = 0; i < mono.length; i++) {
            double s = mono[i] * gain;
            left[i] = s * leftCoeff;
            right[i] = s * rightCoeff;
        }

        return new double[][]{left, right};
    }
}