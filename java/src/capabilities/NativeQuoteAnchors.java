package capabilities;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Collections;
import java.util.List;

/**
 * Provides anchored quote matching and context extraction with explicit bounds.
 * <p>
 * Contract:
 * <ul>
 *   <li>{@code find} accepts nonempty quote, returns all matches with UTF-16 offsets and 1-based line numbers.</li>
 *   <li>{@code context} uses exclusive end offset; validates offsets in range, start &lt; end, and nonnegative context line counts.</li>
 *   <li>Context counts begin outside the entire matched span (first to last line containing match).</li>
 *   <li>Truncated flags indicate that source lines exist outside the selected window.</li>
 *   <li>No phantom trailing empty line is appended.</li>
 *   <li>Source and quote sizes are bounded only by available memory.</li>
 *   <li>Maximum 10,000 matches per find; throws IllegalArgumentException if exceeded.</li>
 *   <li>Context line counts are bounded at 10,000; throws IllegalArgumentException if exceeded.</li>
 * </ul>
 */
public class NativeQuoteAnchors {

    public record QuoteMatch(int startOffset, int endOffset, int startLine, int endLine, String matchedText) {}

public static final class FindResult {
    private final String sourceId;
    private final String sourceTextSha256;
    private final List<QuoteMatch> matches;
    private final boolean ambiguous;

    public FindResult(String sourceId, String sourceTextSha256, List<QuoteMatch> matches, boolean ambiguous) {
        this.sourceId = sourceId;
        this.sourceTextSha256 = sourceTextSha256;
        this.matches = Collections.unmodifiableList(new ArrayList<>(matches));
        this.ambiguous = ambiguous;
    }

    public String sourceId() { return sourceId; }
    public String sourceTextSha256() { return sourceTextSha256; }
    public List<QuoteMatch> matches() { return matches; }
    public boolean ambiguous() { return ambiguous; }
}

    public record ContextWindow(String beforeContext, String matchLine, String afterContext,
                                boolean truncatedBefore, boolean truncatedAfter, boolean ambiguous) {}

    public static FindResult find(String sourceId, String sourceText, String quote) throws NoSuchAlgorithmException {
        if (sourceText == null) {
            throw new IllegalArgumentException("sourceText must not be null");
        }
        if (quote == null || quote.isEmpty()) {
            throw new IllegalArgumentException("Quote must be nonempty");
        }
        String sha256 = sha256(sourceText);
        List<QuoteMatch> matches = new ArrayList<>();
        int[] lineStarts = computeLineStarts(sourceText);
        int idx = 0;
        while ((idx = sourceText.indexOf(quote, idx)) != -1) {
            int start = idx;
            int end = idx + quote.length();
            int startLine = lineNumber(lineStarts, start);
            int endLine = lineNumber(lineStarts, end > 0 ? end - 1 : 0);
            matches.add(new QuoteMatch(start, end, startLine, endLine, sourceText.substring(start, end)));
            if (matches.size() > 10_000) {
                throw new IllegalArgumentException("Too many matches (max 10000)");
            }
            idx++; // advance by 1 to find overlapping matches
        }
        boolean ambiguous = matches.size() > 1;
        return new FindResult(sourceId, sha256, matches, ambiguous);
    }

    public static ContextWindow context(String sourceText, int matchStartOffset, int matchEndOffset,
                                        int linesBefore, int linesAfter, boolean ambiguous) {
        if (sourceText == null) {
            throw new IllegalArgumentException("sourceText must not be null");
        }
        if (matchStartOffset < 0 || matchEndOffset > sourceText.length() || matchStartOffset >= matchEndOffset) {
            throw new IllegalArgumentException("match offsets out of range: start=" + matchStartOffset + " end=" + matchEndOffset + " length=" + sourceText.length());
        }
        if (linesBefore < 0 || linesAfter < 0) {
            throw new IllegalArgumentException("linesBefore and linesAfter must be nonnegative");
        }
        if (linesBefore > 10_000 || linesAfter > 10_000) {
            throw new IllegalArgumentException("Context line counts too large");
        }

        int[] lineStarts = computeLineStarts(sourceText);
        int startLineIdx = lineNumber(lineStarts, matchStartOffset) - 1; // 0-based
        int endLineIdx = lineNumber(lineStarts, matchEndOffset - 1) - 1; // exclusive end, last char at end-1
        int totalLines = lineStarts.length;

        // Context before the matched span
        int beforeStartIdx = Math.max(0, startLineIdx - linesBefore);
        int beforeEndExclusive = startLineIdx;
        boolean truncatedBefore = beforeStartIdx > 0;

        // Context after the matched span
        int afterStartIdx = endLineIdx + 1;
        int afterEndIdx = Math.min(totalLines - 1, endLineIdx + linesAfter);
        boolean truncatedAfter = afterEndIdx < totalLines - 1;

        StringBuilder before = new StringBuilder();
        for (int i = beforeStartIdx; i < beforeEndExclusive; i++) {
            before.append(extractLine(sourceText, lineStarts, i));
        }

        StringBuilder match = new StringBuilder();
        for (int i = startLineIdx; i <= endLineIdx; i++) {
            match.append(extractLine(sourceText, lineStarts, i));
        }

        StringBuilder after = new StringBuilder();
        for (int i = afterStartIdx; i <= afterEndIdx; i++) {
            after.append(extractLine(sourceText, lineStarts, i));
        }

        return new ContextWindow(before.toString(), match.toString(), after.toString(),
                                 truncatedBefore, truncatedAfter, ambiguous);
    }

    private static int[] computeLineStarts(String text) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\r') {
                int next = i + 1;
                if (next < text.length() && text.charAt(next) == '\n') {
                    i = next + 1;
                } else {
                    i++;
                }
                if (i < text.length()) {
                    starts.add(i);
                }
            } else if (c == '\n') {
                i++;
                if (i < text.length()) {
                    starts.add(i);
                }
            } else {
                i++;
            }
        }
        int[] arr = new int[starts.size()];
        for (int j = 0; j < arr.length; j++) {
            arr[j] = starts.get(j);
        }
        return arr;
    }

    private static int lineNumber(int[] lineStarts, int offset) {
        // binary search for largest index where lineStarts[i] <= offset
        int lo = 0, hi = lineStarts.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lineStarts[mid] <= offset) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return hi + 1; // 1-based
    }

    private static String extractLine(String text, int[] lineStarts, int lineIdx) {
        int start = lineStarts[lineIdx];
        int end = (lineIdx + 1 < lineStarts.length) ? lineStarts[lineIdx + 1] : text.length();
        return text.substring(start, end);
    }

    private static String sha256(String text) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
