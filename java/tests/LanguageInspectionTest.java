import capabilities.LanguageInspection;
import capabilities.LanguageInspection.TokenSpan;
import capabilities.LanguageInspection.TokenType;
import java.util.List;
import java.util.Locale;

public class LanguageInspectionTest {
    public static void main(String[] args) {
        // Test 1: empty input
        List<TokenSpan> tokens = LanguageInspection.tokenize("");
        if (!tokens.isEmpty()) throw new AssertionError("empty should give empty list");

        // Test 2: simple sentence
        String text = "Hello, world!";
        tokens = LanguageInspection.tokenize(text);
        int totalLen = 0;
        for (TokenSpan ts : tokens) {
            totalLen += ts.end() - ts.start();
        }
        if (totalLen != text.length()) throw new AssertionError("tokenize does not cover entire text");

        // Test 3: check word tokens
        boolean foundHello = false, foundWorld = false;
        for (TokenSpan ts : tokens) {
            if (ts.type() == TokenType.WORD) {
                if (ts.text().equals("Hello")) foundHello = true;
                if (ts.text().equals("world")) foundWorld = true;
            }
        }
        if (!foundHello) throw new AssertionError("Hello not found as WORD");
        if (!foundWorld) throw new AssertionError("world not found as WORD");

        // Test 4: punctuation
        boolean foundComma = false, foundExcl = false;
        for (TokenSpan ts : tokens) {
            if (ts.type() == TokenType.PUNCTUATION) {
                if (ts.text().equals(",")) foundComma = true;
                if (ts.text().equals("!")) foundExcl = true;
            }
        }
        if (!foundComma) throw new AssertionError("comma not found as PUNCTUATION");
        if (!foundExcl) throw new AssertionError("exclamation not found as PUNCTUATION");

        // Test 5: whitespace
        boolean foundSpace = false;
        for (TokenSpan ts : tokens) {
            if (ts.type() == TokenType.WHITESPACE) {
                foundSpace = true;
                break;
            }
        }
        if (!foundSpace) throw new AssertionError("whitespace not found");

        // Test 6: CRLF handling
        String crlfText = "line1\r\nline2";
        tokens = LanguageInspection.tokenize(crlfText);
        boolean foundCrlf = false;
        for (TokenSpan ts : tokens) {
            if (ts.type() == TokenType.WHITESPACE && ts.text().equals("\r\n")) {
                foundCrlf = true;
                break;
            }
        }
        if (!foundCrlf) throw new AssertionError("CRLF not recognized as whitespace");

        // Test 7: supplementary characters (emoji)
        String emojiText = "Hello \uD83D\uDE00 world";
        tokens = LanguageInspection.tokenize(emojiText);
        boolean foundEmoji = false;
        for (TokenSpan ts : tokens) {
            if (ts.text().equals("\uD83D\uDE00")) {
                if (ts.type() != TokenType.OTHER) throw new AssertionError("emoji should be OTHER");
                foundEmoji = true;
                break;
            }
        }
        if (!foundEmoji) throw new AssertionError("emoji not found");

        // Test 8: sentence spans
        String sentenceText = "Hello world. How are you?";
        List<TokenSpan> sentences = LanguageInspection.sentenceSpans(sentenceText, Locale.ENGLISH);
        if (sentences.size() != 2) throw new AssertionError("expected 2 sentences, got " + sentences.size());
        if (!sentences.get(0).text().equals("Hello world. ")) throw new AssertionError("first sentence mismatch");
        if (!sentences.get(1).text().equals("How are you?")) throw new AssertionError("second sentence mismatch");

        // Test 9: bounds - long string
        StringBuilder sb = new StringBuilder(1000);
        for (int i = 0; i < 1000; i++) sb.append('a');
        String longText = sb.toString();
        tokens = LanguageInspection.tokenize(longText);
        if (tokens.size() != 1) throw new AssertionError("long text should be one word token");
        if (tokens.get(0).type() != TokenType.WORD) throw new AssertionError("long text should be WORD");

        System.out.println("All tests passed.");
    }
}
