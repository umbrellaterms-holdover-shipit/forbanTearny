package capabilities;

/**
 * Maps a character offset in a text to a 1-based line and UTF-16 column.
 * <p>
 * Line breaks are recognized as CRLF (treated as a single newline),
 * standalone CR, or standalone LF. An offset that falls on the LF of a
 * CRLF pair is considered to be at the end of the line that ended with
 * the CR (i.e., the preceding line).
 * </p>
 */
public final class PassageLineMap {

    private PassageLineMap() {
        // utility class
    }

    /**
     * Returns the 1-based line and UTF-16 column for the given offset.
     *
     * @param text   the text to scan, must not be null
     * @param offset the character offset (0-based) in the text, must be between 0 and text.length() inclusive
     * @return an int array of two elements: [line, column]
     * @throws NullPointerException     if text is null
     * @throws IllegalArgumentException if offset is out of bounds
     */
    public static int[] location(String text, int offset) {
        if (text == null) {
            throw new NullPointerException("text must not be null");
        }
        if (offset < 0 || offset > text.length()) {
            throw new IllegalArgumentException("offset out of bounds: " + offset);
        }

        int line = 1;
        int col = 1;
        int len = text.length();

        for (int i = 0; i < offset; i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                // Check for CRLF pair
                if (i + 1 < len && text.charAt(i + 1) == '\n') {
                    if (i + 1 == offset) {
                        // Offset is at the LF of a CRLF; treat as end of preceding line.
                        // Break without processing the CR, so line/col remain as before the CR.
                        break;
                    } else {
                        // Normal CRLF line break
                        line++;
                        col = 1;
                        i++; // skip the LF
                    }
                } else {
                    // Standalone CR
                    line++;
                    col = 1;
                }
            } else if (c == '\n') {
                // Standalone LF
                line++;
                col = 1;
            } else {
                col++;
            }
        }

        return new int[]{line, col};
    }
}