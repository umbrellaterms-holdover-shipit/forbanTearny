package capabilities;

/**
 * Converts a byte array into a 2D integer heatmap grid.
 * 
 * <p>The method reads unsigned bytes from the input array starting at the given
 * offset and fills a {@code height × width} grid in row-major order. If the
 * input does not contain enough data for the entire grid, missing cells are
 * set to -1.
 * 
 * <p>Input validation:
 * <ul>
 *   <li>{@code width} and {@code height} must be positive.
 *   <li>{@code width * height} must not exceed 1,048,576.
 *   <li>{@code offset} must be non-negative.
 * </ul>
 * 
 * @param x      the byte array (not null, not modified)
 * @param width  the number of columns (positive)
 * @param height the number of rows (positive)
 * @param offset the starting index in {@code x} (non-negative)
 * @return a new {@code int[height][width]} with unsigned values or -1
 * @throws IllegalArgumentException if any bound is violated
 */
public final class InstrumentGenomeHeatmap {

    /**
     * Extracts a rectangular grid of unsigned byte values from a linear byte array.
     *
     * @param x      the source byte array (not modified)
     * @param width  number of columns in the output grid (&gt; 0)
     * @param height number of rows in the output grid (&gt; 0)
     * @param offset non-negative index in {@code x} where reading starts
     * @return a new {@code int[height][width]} with values in 0..255 or -1 for absent cells
     * @throws IllegalArgumentException if width ≤ 0, height ≤ 0, offset < 0,
     *                                  or width * height > 1_048_576
     */
    public static int[][] cells(byte[] x, int width, int height, int offset) {
        // Validate input bounds
        if (width <= 0) {
            throw new IllegalArgumentException("width must be positive, got " + width);
        }
        if (height <= 0) {
            throw new IllegalArgumentException("height must be positive, got " + height);
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative, got " + offset);
        }

        // Use long to avoid overflow when multiplying ints
        final long product = (long) width * height;
        if (product > 1_048_576L) {
            throw new IllegalArgumentException(
                "width * height (" + product + ") exceeds 1,048,576");
        }

        // Allocate the output grid
        final int[][] grid = new int[height][width];

        // Fill row by row
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                // Use long arithmetic to avoid overflow when offset is large
                final long srcIndex = (long) offset + (long) row * width + col;
                if (srcIndex < x.length) {
                    // Convert signed byte to unsigned int (0-255)
                    grid[row][col] = x[(int) srcIndex] & 0xFF;
                } else {
                    grid[row][col] = -1;
                }
            }
        }

        return grid;
    }
}
