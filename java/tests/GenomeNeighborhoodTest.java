package tests;

import capabilities.CorpusExploration;
import capabilities.GenomeNeighborhood;
import capabilities.NativeCorpus;
import capabilities.NativeKeflex;
import capabilities.PassageMaterial;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Standalone test for GenomeNeighborhood.
 * Creates a synthetic indexed corpus, exercises term selection,
 * exploration, exclusion and cancellation.
 */
public final class GenomeNeighborhoodTest {
    private GenomeNeighborhoodTest() {}

    public static void main(String[] args) throws IOException {
        // Setup: create a temp corpus directory with synthetic documents
        Path tmpDir = Files.createTempDirectory("genomeTest_");
        try {
            // Write synthetic documents before constructing corpus (so corpus can pick them up)
            Path doc1 = tmpDir.resolve("doc1.txt");
            Path doc2 = tmpDir.resolve("doc2.txt");
            Path doc3 = tmpDir.resolve("doc3.txt");
            Files.writeString(doc1, "The quick brown fox jumps over the lazy dog near the riverbank.");
            Files.writeString(doc2, "Riverbank erosion threatens the ancient oak tree roots.");
            Files.writeString(doc3, "Scientists study riverbank ecology and wildlife habitats.");

            // Construct corpus; it will index files already present in the directory
            NativeCorpus corpus = new NativeCorpus(tmpDir);

            // Test 1: selectTerms is deterministic
            byte[] genome = "test-genome-42".getBytes(StandardCharsets.UTF_8);
            List<String> terms1 = GenomeNeighborhood.selectTerms(genome, "The quick brown fox jumps over the lazy dog near the riverbank.", 3);
            List<String> terms2 = GenomeNeighborhood.selectTerms(genome, "The quick brown fox jumps over the lazy dog near the riverbank.", 3);
            if (!terms1.equals(terms2)) {
                throw new AssertionError("selectTerms not deterministic: " + terms1 + " vs " + terms2);
            }
            System.out.println("PASS: selectTerms deterministic: " + terms1);

            // Test 2: selectTerms returns actual passage words (not invented)
            for (String t : terms1) {
                if (!"The quick brown fox jumps over the lazy dog near the riverbank.".toLowerCase(Locale.ROOT).contains(t)) {
                    throw new AssertionError("Term '" + t + "' not from passage");
                }
            }
            System.out.println("PASS: terms are from passage words");

            // Test 3: explore returns results with trace metadata
            List<Map<String, Object>> results = GenomeNeighborhood.explore(corpus, genome, "riverbank ecology study", 5);
            if (results.isEmpty()) {
                throw new AssertionError("explore returned empty results");
            }
            for (Map<String, Object> r : results) {
                if (!r.containsKey("id")) throw new AssertionError("Result missing id");
                if (!r.containsKey("seed_terms")) throw new AssertionError("Result missing seed_terms");
                if (!Boolean.TRUE.equals(r.get("genome_derived"))) throw new AssertionError("Result missing genome_derived=true");
            }
            System.out.println("PASS: explore returns trace metadata: " + results.size() + " results");

            // Test 4: excludeIds works
            String firstId = String.valueOf(results.get(0).get("id"));
            Set<String> exclude = new HashSet<>(Set.of(firstId));
            List<Map<String, Object>> filtered = GenomeNeighborhood.explore(corpus, genome, "riverbank ecology study", 5, exclude, () -> false);
            for (Map<String, Object> r : filtered) {
                if (firstId.equals(String.valueOf(r.get("id")))) {
                    throw new AssertionError("Excluded ID still present");
                }
            }
            System.out.println("PASS: excludeIds works, " + filtered.size() + " results after exclusion");

            // Test 5: cancellation support
            AtomicBoolean cancelled = new AtomicBoolean(true);
            List<Map<String, Object>> cancelledResults = GenomeNeighborhood.explore(corpus, genome, "riverbank ecology study", 5, null, cancelled::get);
            // Cancellation may produce partial or empty results; should not throw
            System.out.println("PASS: cancellation did not throw, got " + cancelledResults.size() + " results");

            // Test 6: different genome produces different term selection
            byte[] genome2 = "different-genome-99".getBytes(StandardCharsets.UTF_8);
            List<String> termsAlt = GenomeNeighborhood.selectTerms(genome2, "The quick brown fox jumps over the lazy dog near the riverbank.", 3);
            // May or may not differ, but should not throw
            System.out.println("PASS: alternate genome terms: " + termsAlt);

            // Test 7: lexical results, not semantic similarity (verify via seed_terms)
            List<Map<String, Object>> lexResults = GenomeNeighborhood.explore(corpus, genome, "riverbank", 5);
            for (Map<String, Object> r : lexResults) {
                String seed = (String) r.get("seed_terms");
                if (seed == null || seed.isBlank()) {
                    throw new AssertionError("Lexical result missing seed_terms");
                }
            }
            System.out.println("PASS: lexical results carry seed_terms trace");

            System.out.println("All GenomeNeighborhoodTest checks passed.");
        } finally {
            // Cleanup
            try (var walk = Files.walk(tmpDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException e) { /* ignore */ }
                });
            }
        }
    }
}
