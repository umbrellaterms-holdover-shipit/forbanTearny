import capabilities.NativeWordGarden;
import java.util.*;

public class NativeWordGardenTest {
    public static void main(String[] args) {
        testSeedWords();
        testWordModel();
        testProposeWord();
        testProposeWordExclude();
        testInvalidOrder();
        testInvalidBoost();
        testEmptyModel();
        testInvalidLengthRange();
        System.out.println("All NativeWordGarden tests passed.");
    }

    static void testSeedWords() {
        List<String> seeds = NativeWordGarden.seedWords("Hello World! This is a test.");
        List<String> expected = List.of("ello", "orld", "his", "is", "a", "test");
        if (!seeds.equals(expected)) throw new AssertionError("seedWords mismatch: " + seeds);
        List<String> empty = NativeWordGarden.seedWords("123 456");
        if (!empty.isEmpty()) throw new AssertionError("expected empty: " + empty);
    }

    static void testWordModel() {
        List<String> seeds = List.of("ab", "abc");
        List<Map.Entry<String, Boolean>> feedback = new ArrayList<>();
        Map<String, Map<String, Double>> model = NativeWordGarden.wordModel(seeds, feedback, 2, 4);
        if (model.isEmpty()) throw new AssertionError("model empty");
    }

    static void testProposeWord() {
        List<String> seeds = List.of("test", "tester", "testing");
        List<Map.Entry<String, Boolean>> feedback = new ArrayList<>();
        Map<String, Map<String, Double>> model = NativeWordGarden.wordModel(seeds, feedback, 2, 4);
        Random rng = new Random(42);
        String word = NativeWordGarden.proposeWord(model, rng, 4, 8, 100);
        if (word == null) throw new AssertionError("should generate a word");
        if (word.length() < 4 || word.length() > 8) throw new AssertionError("length out of range: " + word);
        if (!word.matches("[a-z]+")) throw new AssertionError("invalid characters: " + word);
    }

    static void testProposeWordExclude() {
        List<String> seeds = List.of("cat", "dog");
        List<Map.Entry<String, Boolean>> feedback = new ArrayList<>();
        Map<String, Map<String, Double>> model = NativeWordGarden.wordModel(seeds, feedback, 2, 4);
        Random rng = new Random(42);
        String word = NativeWordGarden.proposeWord(model, rng, 3, 5, Set.of("cat", "dog"), 100);
        if (word != null && (word.equals("cat") || word.equals("dog")))
            throw new AssertionError("excluded word returned: " + word);
    }

    static void testInvalidOrder() {
        try {
            NativeWordGarden.wordModel(List.of("a"), List.of(), 0, 4);
            throw new AssertionError("expected exception");
        } catch (IllegalArgumentException e) { /* expected */ }
        try {
            NativeWordGarden.wordModel(List.of("a"), List.of(), 6, 4);
            throw new AssertionError("expected exception");
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testInvalidBoost() {
        try {
            NativeWordGarden.wordModel(List.of("a"), List.of(), 2, 0);
            throw new AssertionError("expected exception");
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testEmptyModel() {
        try {
            NativeWordGarden.proposeWord(Map.of(), new Random(), 4, 8, 100);
            throw new AssertionError("expected exception");
        } catch (IllegalArgumentException e) { /* expected */ }
    }

    static void testInvalidLengthRange() {
        try {
            NativeWordGarden.proposeWord(Map.of("^", Map.of("a", 1.0)), new Random(), 5, 4, 100);
            throw new AssertionError("expected exception");
        } catch (IllegalArgumentException e) { /* expected */ }
    }
}
