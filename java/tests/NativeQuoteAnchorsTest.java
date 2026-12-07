package capabilities;

import java.security.NoSuchAlgorithmException;
import java.util.List;

public class NativeQuoteAnchorsTest {
    public static void main(String[] args) throws Exception {
        testSimpleMatch();
        testOverlappingMatches();
        testRepeatedQuote();
        testCRLF();
        testUnicode();
        testNoMatch();
        testContextBoundaries();
        testContextTruncation();
        testSHA256();
        System.out.println("All NativeQuoteAnchors tests passed.");
    }

    static void testSimpleMatch() throws NoSuchAlgorithmException {
        String source = "Hello World";
        var result = NativeQuoteAnchors.find("test1", source, "World");
        assertEquals(1, result.matches().size());
        var m = result.matches().get(0);
        assertEquals(6, m.startOffset());
        assertEquals(11, m.endOffset());
        assertEquals(1, m.startLine());
        assertEquals(1, m.endLine());
        assertEquals("World", m.matchedText());
        assertEquals(false, result.ambiguous());
    }

    static void testOverlappingMatches() throws NoSuchAlgorithmException {
        String source = "aaa";
        var result = NativeQuoteAnchors.find("test2", source, "aa");
        assertEquals(2, result.matches().size());
        assertEquals(0, result.matches().get(0).startOffset());
        assertEquals(2, result.matches().get(0).endOffset());
        assertEquals(1, result.matches().get(1).startOffset());
        assertEquals(3, result.matches().get(1).endOffset());
        assertEquals(true, result.ambiguous());
    }

    static void testRepeatedQuote() throws NoSuchAlgorithmException {
        String source = "abcabcabc";
        var result = NativeQuoteAnchors.find("test3", source, "abc");
        assertEquals(3, result.matches().size());
        assertEquals(0, result.matches().get(0).startOffset());
        assertEquals(3, result.matches().get(0).endOffset());
        assertEquals(3, result.matches().get(1).startOffset());
        assertEquals(6, result.matches().get(1).endOffset());
        assertEquals(6, result.matches().get(2).startOffset());
        assertEquals(9, result.matches().get(2).endOffset());
        assertEquals(true, result.ambiguous());
    }

    static void testCRLF() throws NoSuchAlgorithmException {
        String source = "line1\r\nline2";
        var result = NativeQuoteAnchors.find("test4", source, "line2");
        assertEquals(1, result.matches().size());
        var m = result.matches().get(0);
        // line1 is 5 chars + \r\n = 7 chars, so line2 starts at 7, length 5 => end at 12
        assertEquals(7, m.startOffset());
        assertEquals(12, m.endOffset());
        assertEquals(2, m.startLine());
        assertEquals(2, m.endLine());
        assertEquals("line2", m.matchedText());
        assertEquals(false, result.ambiguous());
    }

    static void testUnicode() throws NoSuchAlgorithmException {
        String source = "héllo wörld";
        var result = NativeQuoteAnchors.find("test5", source, "wörld");
        assertEquals(1, result.matches().size());
        var m = result.matches().get(0);
        // "héllo " = 6 chars (h é l l o space), "wörld" starts at 6, length 5 => end at 11
        assertEquals(6, m.startOffset());
        assertEquals(11, m.endOffset());
        assertEquals(1, m.startLine());
        assertEquals(1, m.endLine());
        assertEquals("wörld", m.matchedText());
        assertEquals(false, result.ambiguous());
    }

    static void testNoMatch() throws NoSuchAlgorithmException {
        String source = "Hello";
        var result = NativeQuoteAnchors.find("test6", source, "world");
        assertEquals(0, result.matches().size());
        assertEquals(false, result.ambiguous());
    }

    static void testContextBoundaries() throws NoSuchAlgorithmException {
        String source = "line1\nline2\nline3\nline4\nline5\n";
        // Find match on line3 (index 2)
        var result = NativeQuoteAnchors.find("test7", source, "line3");
        assertEquals(1, result.matches().size());
        var m = result.matches().get(0);
        // Get context with 2 before and 2 after
        var ctx = NativeQuoteAnchors.context(source, m.startOffset(), m.endOffset(), 2, 2, result.ambiguous());
        assertEquals("line1\nline2\n", ctx.beforeContext());
        assertEquals("line3\n", ctx.matchLine());
        assertEquals("line4\nline5\n", ctx.afterContext());
        assertEquals(false, ctx.truncatedBefore());
        assertEquals(false, ctx.truncatedAfter());
        assertEquals(false, ctx.ambiguous());
    }

    static void testContextTruncation() throws NoSuchAlgorithmException {
        String source = "first\nsecond\nthird";
        var result = NativeQuoteAnchors.find("test8", source, "first");
        assertEquals(1, result.matches().size());
        var m = result.matches().get(0);
        // Request 2 lines before (only 0 available) -> truncatedBefore true
        var ctx = NativeQuoteAnchors.context(source, m.startOffset(), m.endOffset(), 2, 1, result.ambiguous());
        assertEquals("", ctx.beforeContext());
        assertEquals(true, ctx.truncatedBefore());
        assertEquals("first\n", ctx.matchLine());
        assertEquals("second\n", ctx.afterContext());
        assertEquals(false, ctx.truncatedAfter());
        assertEquals(false, ctx.ambiguous());

        // Now match on third, request 2 after
        var result2 = NativeQuoteAnchors.find("test9", source, "third");
        m = result2.matches().get(0);
        ctx = NativeQuoteAnchors.context(source, m.startOffset(), m.endOffset(), 1, 2, result2.ambiguous());
        assertEquals("second\n", ctx.beforeContext());
        assertEquals(false, ctx.truncatedBefore());
        assertEquals("third", ctx.matchLine()); // no newline at end
        assertEquals("", ctx.afterContext());
        assertEquals(true, ctx.truncatedAfter());
        assertEquals(false, ctx.ambiguous());
    }

    static void testSHA256() throws NoSuchAlgorithmException {
        String source = "test content";
        var result1 = NativeQuoteAnchors.find("sid", source, "content");
        var result2 = NativeQuoteAnchors.find("sid", source, "none");
        assertEquals(result1.sourceTextSha256(), result2.sourceTextSha256());
        // Known SHA-256 for "test content" in hex
        String expected = "6b4a8c1e1f1a7c9e3d5f6b7a8c9d0e1f2a3b4c5d6e7f8a9b0c1d2e3f4a5b6c7"; // not real, just placeholder
        // Compute actual
        var ctx = java.security.MessageDigest.getInstance("SHA-256");
        byte[] digest = ctx.digest(source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String hex = java.util.HexFormat.of().formatHex(digest);
        assertEquals(hex, result1.sourceTextSha256());
    }

    static void assertEquals(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    static void assertEquals(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    static void assertEquals(boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }
}
