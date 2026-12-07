package capabilities;

import java.util.*;

public class NativeBooleanQueryTest {
    private static int failures = 0;

    public static void main(String[] args) {
        testSimpleTerm();
        testSimpleTermMissing();
        testAnd();
        testAndMissing();
        testOr();
        testNot();
        testNotFails();
        testPrecedenceNotBeforeAnd();
        testPrecedenceAndBeforeOr();
        testParenthesesOverride();
        testNestedGroups();
        testQuotedPhrase();
        testQuotedPhraseMissing();
        testImplicitAnd();
        testCaseInsensitive();
        testUnicodeNormalization();
        testMissingTerms();
        testMalformedUnterminatedQuote();
        testMalformedEmptyPhrase();
        testMalformedMissingOperandAfterNot();
        testMalformedUnmatchedParen();
        testMalformedExtraClosingParen();
        testOverLimitInput();
        testMaxDepth();
        testMultipleNot();
        testComplexQuery();
        testReadableExpression();
        if (failures > 0) {
            throw new AssertionError(failures + " test(s) failed");
        }
        System.out.println("All NativeBooleanQuery tests passed.");
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) { failures++; throw new AssertionError("FAIL: " + msg); }
    }

    private static void assertFalse(boolean condition, String msg) {
        if (condition) { failures++; throw new AssertionError("FAIL: " + msg); }
    }

    private static void assertThrows(Class<?> exc, Runnable r, String msg) {
        try { r.run(); failures++; throw new AssertionError("FAIL: " + msg + " - no exception"); }
        catch (Exception e) { if (!exc.isInstance(e)) { failures++; throw new AssertionError("FAIL: " + msg + " - wrong exception: " + e); } }
    }

    private static void assertNotNull(Object o, String msg) {
        if (o == null) { failures++; throw new AssertionError("FAIL: " + msg + " - null"); }
    }

    private static void assertTrue(boolean condition) {
        if (!condition) { failures++; throw new AssertionError("FAIL"); }
    }

    private static void assertFalse(boolean condition) {
        if (condition) { failures++; throw new AssertionError("FAIL"); }
    }

    private static void assertThrows(Class<?> exc, Runnable r) {
        try { r.run(); failures++; throw new AssertionError("FAIL - no exception"); }
        catch (Exception e) { if (!exc.isInstance(e)) { failures++; throw new AssertionError("FAIL - wrong exception: " + e); } }
    }

    private static void assertNotNull(Object o) {
        if (o == null) { failures++; throw new AssertionError("FAIL - null"); }
    }

    // Test methods follow

    static void testSimpleTerm() {
        var expr = NativeBooleanQuery.parse("hello");
        var result = NativeBooleanQuery.evaluate(expr, "hello world");
        assertTrue(result.matched());
        assertTrue(result.matchedTerms().contains("hello"));
    }

    static void testSimpleTermMissing() {
        var expr = NativeBooleanQuery.parse("hello");
        var result = NativeBooleanQuery.evaluate(expr, "goodbye world");
        assertFalse(result.matched());
        assertTrue(result.matchedTerms().isEmpty());
    }

    static void testAnd() {
        var expr = NativeBooleanQuery.parse("hello AND world");
        var result = NativeBooleanQuery.evaluate(expr, "hello beautiful world");
        assertTrue(result.matched());
        assertTrue(result.matchedTerms().containsAll(Set.of("hello","world")));
    }

    static void testAndMissing() {
        var expr = NativeBooleanQuery.parse("hello AND world");
        var result = NativeBooleanQuery.evaluate(expr, "hello there");
        assertFalse(result.matched());
    }

    static void testOr() {
        var expr = NativeBooleanQuery.parse("hello OR world");
        var result = NativeBooleanQuery.evaluate(expr, "hello there");
        assertTrue(result.matched());
        assertTrue(result.matchedTerms().contains("hello"));
    }

    static void testNot() {
        var expr = NativeBooleanQuery.parse("hello NOT world");
        var result = NativeBooleanQuery.evaluate(expr, "hello there");
        assertTrue(result.matched());
        assertTrue(result.matchedTerms().contains("hello"));
    }

    static void testNotFails() {
        var expr = NativeBooleanQuery.parse("hello NOT world");
        var result = NativeBooleanQuery.evaluate(expr, "hello world");
        assertFalse(result.matched());
    }

    static void testPrecedenceNotBeforeAnd() {
        // NOT binds tighter than AND: NOT hello AND world => (NOT hello) AND world
        var expr = NativeBooleanQuery.parse("NOT hello AND world");
        var result = NativeBooleanQuery.evaluate(expr, "world");
        assertTrue(result.matched()); // world present, hello absent -> true
        assertTrue(result.matchedTerms().contains("world"));
    }

    static void testPrecedenceAndBeforeOr() {
        // hello OR foo AND bar => hello OR (foo AND bar)
        var expr = NativeBooleanQuery.parse("hello OR foo AND bar");
        var result = NativeBooleanQuery.evaluate(expr, "hello");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "foo");
        assertFalse(result.matched()); // foo alone not enough
        result = NativeBooleanQuery.evaluate(expr, "foo bar");
        assertTrue(result.matched());
    }

    static void testParenthesesOverride() {
        var expr = NativeBooleanQuery.parse("(hello OR foo) AND bar");
        var result = NativeBooleanQuery.evaluate(expr, "hello bar");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "foo bar");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "hello foo");
        assertFalse(result.matched());
    }

    static void testNestedGroups() {
        var expr = NativeBooleanQuery.parse("a AND (b OR (c AND d))");
        var result = NativeBooleanQuery.evaluate(expr, "a b");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "a c d");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "a c");
        assertFalse(result.matched());
    }

    static void testQuotedPhrase() {
        var expr = NativeBooleanQuery.parse("\"hello world\"");
        var result = NativeBooleanQuery.evaluate(expr, "hello world");
        assertTrue(result.matched());
        assertTrue(result.matchedTerms().containsAll(Set.of("hello","world")));
    }

    static void testQuotedPhraseMissing() {
        var expr = NativeBooleanQuery.parse("\"hello world\"");
        var result = NativeBooleanQuery.evaluate(expr, "hello there world");
        assertFalse(result.matched());
    }

    static void testImplicitAnd() {
        var expr = NativeBooleanQuery.parse("hello world");
        var result = NativeBooleanQuery.evaluate(expr, "hello beautiful world");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "hello");
        assertFalse(result.matched());
    }

    static void testCaseInsensitive() {
        var expr = NativeBooleanQuery.parse("Hello");
        var result = NativeBooleanQuery.evaluate(expr, "hello");
        assertTrue(result.matched());
    }

    static void testUnicodeNormalization() {
        var expr = NativeBooleanQuery.parse("café");
        var result = NativeBooleanQuery.evaluate(expr, "cafe\u0301"); // decomposed é
        assertTrue(result.matched());
    }

    static void testMissingTerms() {
        var expr = NativeBooleanQuery.parse("nonexistent");
        var result = NativeBooleanQuery.evaluate(expr, "something else");
        assertFalse(result.matched());
    }

    static void testMalformedUnterminatedQuote() {
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse("\"hello"));
    }

    static void testMalformedEmptyPhrase() {
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse("\"\""));
    }

    static void testMalformedMissingOperandAfterNot() {
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse("NOT"));
    }

    static void testMalformedUnmatchedParen() {
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse("(hello"));
    }

    static void testMalformedExtraClosingParen() {
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse("hello)"));
    }

    static void testOverLimitInput() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1001; i++) sb.append('a');
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse(sb.toString()));
    }

    static void testMaxDepth() {
        // Build deeply nested expression
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 21; i++) sb.append('(');
        sb.append('x');
        for (int i = 0; i < 21; i++) sb.append(')');
        assertThrows(IllegalArgumentException.class, () -> NativeBooleanQuery.parse(sb.toString()));
    }

    static void testMultipleNot() {
        var expr = NativeBooleanQuery.parse("NOT NOT hello");
        var result = NativeBooleanQuery.evaluate(expr, "hello");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "world");
        assertFalse(result.matched());
    }

    static void testComplexQuery() {
        var expr = NativeBooleanQuery.parse("(\"quick brown\" OR fox) AND NOT lazy");
        var result = NativeBooleanQuery.evaluate(expr, "the quick brown fox jumps");
        assertTrue(result.matched());
        result = NativeBooleanQuery.evaluate(expr, "quick brown fox is lazy");
        assertFalse(result.matched());
    }

    static void testReadableExpression() {
        var expr = NativeBooleanQuery.parse("hello OR (foo AND bar)");
        assertNotNull(expr.toString());
        assertTrue(expr.toString().contains("OR") || expr.toString().contains("AND"));
    }
}
