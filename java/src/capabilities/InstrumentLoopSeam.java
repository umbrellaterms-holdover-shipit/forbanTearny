package capabilities;

public final class InstrumentLoopSeam {
    /**
     * Computes the RMS difference between two segments of the array x:
     * the last {@code width} samples before index {@code to} (i.e., indices
     * {@code [to-width, to-1]}) and the first {@code width} samples after index
     * {@code from} (i.e., indices {@code [from, from+width-1]}).
     *
     * @param x     array of finite doubles, not null
     * @param from  start index of the second segment (inclusive)
     * @param to    end index of the first segment (exclusive), must satisfy {@code width <= to - from}
     * @param width number of samples to compare, must be >= 1
     * @return root-mean-square difference of the two segments
     * @throws IllegalArgumentException if any precondition is violated
     */
    public static double error(double[] x, int from, int to, int width) {
        // Precondition checks
        if (x == null) {
            throw new IllegalArgumentException("x must not be null");
        }
        if (width < 1) {
            throw new IllegalArgumentException("width must be at least 1");
        }
        if (from < 0 || from >= x.length) {
            throw new IllegalArgumentException("from out of bounds: " + from);
        }
        if (to < 0 || to > x.length) {
            throw new IllegalArgumentException("to out of bounds: " + to);
        }
        if (width > to - from) {
            throw new IllegalArgumentException("width exceeds to-from range");
        }
        if (to - width < 0) {
            throw new IllegalArgumentException("to - width out of bounds: " + (to - width));
        }
        if (from + width > x.length) {
            throw new IllegalArgumentException("from + width out of bounds: " + (from + width));
        }
        // Compute sum of squared differences
        double sum = 0.0;
        for (int i = 0; i < width; i++) {
            double a = x[to - width + i];
            double b = x[from + i];
            double diff = a - b;
            sum += diff * diff;
        }
        return Math.sqrt(sum / width);
    }
}