import capabilities.NativeLanguage;
import capabilities.NativeLanguage.Span;
import java.util.List;
import java.util.Locale;

public final class NativeLanguageTest {

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + " expected: " + expected + " but got: " + actual);
        }
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + " expected: " + expected + " but got: " + actual);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        if (condition) {
            throw new AssertionError(message);
        }
    }

    private static void emptyInput() {
        assertTrue(NativeLanguage.wordTokens("").isEmpty(), "empty wordTokens");
        assertTrue(NativeLanguage.whitespaceTokens("").isEmpty(), "empty whitespaceTokens");
        assertTrue(NativeLanguage.punctuationTokens("").isEmpty(), "empty punctuationTokens");
        assertTrue(NativeLanguage.sentenceSpans("").isEmpty(), "empty sentenceSpans");
    }

    private static void wordTokensBasic() {
        List<Span> spans = NativeLanguage.wordTokens("Hello, World!");
        assertEquals(2, spans.size(), "wordTokensBasic size");
        assertEquals(new Span(0, 5, "Hello"), spans.get(0), "wordTokensBasic span0");
        assertEquals(new Span(7, 12, "World"), spans.get(1), "wordTokensBasic span1");
    }

    private static void whitespaceTokensBasic() {
        List<Span> spans = NativeLanguage.whitespaceTokens("Hello, World!  ");
        assertEquals(2, spans.size(), "whitespaceTokensBasic size");
        assertEquals(new Span(6, 7, " "), spans.get(0), "whitespaceTokensBasic span0");
        assertEquals(new Span(13, 15, "  "), spans.get(1), "whitespaceTokensBasic span1");
    }

    private static void punctuationTokensBasic() {
        List<Span> spans = NativeLanguage.punctuationTokens("Hello, World!");
        assertEquals(2, spans.size(), "punctuationTokensBasic size");
        assertEquals(new Span(5, 6, ","), spans.get(0), "punctuationTokensBasic span0");
        assertEquals(new Span(12, 13, "!"), spans.get(1), "punctuationTokensBasic span1");
    }

    private static void sentenceSpansBasic() {
        List<Span> spans = NativeLanguage.sentenceSpans("Hello. World!");
        assertEquals(2, spans.size(), "sentenceSpansBasic size");
        assertEquals(new Span(0, 6, "Hello."), spans.get(0), "sentenceSpansBasic span0");
        assertEquals(new Span(6, 13, " World!"), spans.get(1), "sentenceSpansBasic span1");
    }

    private static void sentenceSpansLocale() {
        List<Span> spans = NativeLanguage.sentenceSpans("Hello. World!", Locale.ENGLISH);
        assertEquals(2, spans.size(), "sentenceSpansLocale size");
    }

    private static void supplementaryUnicode() {
        String s = "\uD83D\uDE00hello";
        List<Span> word = NativeLanguage.wordTokens(s);
        assertEquals(1, word.size(), "supplementaryUnicode word size");
        assertEquals(new Span(2, 7, "hello"), word.get(0), "supplementaryUnicode word span");
        assertTrue(NativeLanguage.whitespaceTokens(s).isEmpty(), "supplementaryUnicode whitespace");
        assertTrue(NativeLanguage.punctuationTokens(s).isEmpty(), "supplementaryUnicode punctuation");
        List<Span> sentences = NativeLanguage.sentenceSpans(s);
        assertEquals(1, sentences.size(), "supplementaryUnicode sentence size");
        assertEquals(new Span(0, 7, s), sentences.get(0), "supplementaryUnicode sentence span");
    }

    private static void combiningMarks() {
        String s = "e\u0301";
        List<Span> word = NativeLanguage.wordTokens(s);
        assertEquals(1, word.size(), "combiningMarks word size");
        assertEquals(new Span(0, 2, s), word.get(0), "combiningMarks word span");
    }

    private static void crlfHandling() {
        String s = "hello\r\nworld";
        List<Span> whitespace = NativeLanguage.whitespaceTokens(s);
        assertEquals(1, whitespace.size(), "crlfHandling whitespace size");
        assertEquals(new Span(5, 7, "\r\n"), whitespace.get(0), "crlfHandling whitespace span");
        List<Span> words = NativeLanguage.wordTokens(s);
        assertEquals(2, words.size(), "crlfHandling words size");
        assertEquals(new Span(0, 5, "hello"), words.get(0), "crlfHandling words span0");
        assertEquals(new Span(7, 12, "world"), words.get(1), "crlfHandling words span1");
    }

    private static void mixedUnicodeSentenceBoundaries() {
        String s = "Hello. \u4F60\u597D\u3002Goodbye.";
        List<Span> sentences = NativeLanguage.sentenceSpans(s, Locale.CHINESE);
        assertFalse(sentences.isEmpty(), "mixedUnicodeSentenceBoundaries not empty");
        for (Span sp : sentences) {
            assertEquals(sp.text(), s.substring(sp.start(), sp.end()), "mixedUnicodeSentenceBoundaries substring match");
        }
    }

    private static void exactOffsetsAndNoOverlap() {
        String s = "a b c";
        List<Span> words = NativeLanguage.wordTokens(s);
        assertEquals(3, words.size(), "exactOffsetsAndNoOverlap size");
        assertEquals(new Span(0, 1, "a"), words.get(0), "exactOffsetsAndNoOverlap span0");
        assertEquals(new Span(2, 3, "b"), words.get(1), "exactOffsetsAndNoOverlap span1");
        assertEquals(new Span(4, 5, "c"), words.get(2), "exactOffsetsAndNoOverlap span2");
        for (int i = 1; i < words.size(); i++) {
            assertTrue(words.get(i-1).end() <= words.get(i).start(), "exactOffsetsAndNoOverlap nonoverlap at " + i);
        }
    }

    public static void main(String[] args) {
        emptyInput();
        wordTokensBasic();
        whitespaceTokensBasic();
        punctuationTokensBasic();
        sentenceSpansBasic();
        sentenceSpansLocale();
        supplementaryUnicode();
        combiningMarks();
        crlfHandling();
        mixedUnicodeSentenceBoundaries();
        exactOffsetsAndNoOverlap();
        System.out.println("All NativeLanguage tests passed.");
    }

    private NativeLanguageTest() {}
}
