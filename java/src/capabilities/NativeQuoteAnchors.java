package capabilities;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

public class NativeQuoteAnchors {

    public record QuoteMatch(int startOffset, int endOffset, int startLine, int endLine, String matchedText) {}

    public record FindResult(String sourceId, String sourceTextSha256, List<QuoteMatch> matches, boolean ambiguous) {}

    public record ContextWindow(String beforeContext, String matchLine, String afterContext,
                                boolean truncatedBefore, boolean truncatedAfter, boolean ambiguous) {}

    public static FindResult find(String sourceId, String sourceText, String quote) throws NoSuchAlgorithmException {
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
            idx++; // advance by 1 to find overlapping matches
        }
        boolean ambiguous = matches.size() > 1;
        return new FindResult(sourceId, sha256, matches, ambiguous);
    }

    public static ContextWindow context(String sourceText, int matchStartOffset, int matchEndOffset,
                                        int linesBefore, int linesAfter, boolean ambiguous) {
        int[] lineStarts = computeLineStarts(sourceText);
        int matchLineIdx = lineNumber(lineStarts, matchStartOffset) - 1; // 0-based index
        int totalLines = lineStarts.length;

        int beforeStartIdx = Math.max(0, matchLineIdx - linesBefore);
        int afterEndIdx = Math.min(totalLines - 1, matchLineIdx + linesAfter);
        boolean truncatedBefore = beforeStartIdx > 0;
        boolean truncatedAfter = afterEndIdx < totalLines - 1;

        // Build before context
        StringBuilder before = new StringBuilder();
        for (int i = beforeStartIdx; i < matchLineIdx; i++) {
            String line = extractLine(sourceText, lineStarts, i);
            before.append(line);
        }
        String matchLine = extractLine(sourceText, lineStarts, matchLineIdx);

        // Build after context
        StringBuilder after = new StringBuilder();
        for (int i = matchLineIdx + 1; i <= afterEndIdx; i++) {
            String line = extractLine(sourceText, lineStarts, i);
            after.append(line);
        }

        return new ContextWindow(before.toString(), matchLine, after.toString(),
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
                starts.add(i);
            } else if (c == '\n') {
                i++;
                starts.add(i);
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
