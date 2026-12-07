import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * Standalone fixture verifying the bucket I/O optimization in NativeCorpus.
 * Checks that bucket file opens are bounded by the number of segments
 * (not per term per segment) and that search results remain correct.
 */
public final class NativeCorpusQueryIoTest {

    static void check(boolean b, String msg) {
        if (!b) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("query-io-test");
        try {
            Path root = Files.createDirectory(temp.resolve("source"));
            Path index = temp.resolve("index");

            // Create a few small documents with known terms.
            // All documents will likely end up in a single segment (small corpus).
            Path d1 = root.resolve("doc1.txt");
            Files.writeString(d1, "The quick brown fox jumps over the lazy dog.");
            Path d2 = root.resolve("doc2.txt");
            Files.writeString(d2, "A quick brown dog jumps over a lazy fox.");
            Path d3 = root.resolve("doc3.txt");
            Files.writeString(d3, "The lazy cat sleeps all day.");

            // Index
            var repo = new NativeCorpus(index);
            repo.scan(root, m -> {}, () -> false);

            // Reset instrumentation
            NativeCorpus.resetBucketFileOpens();

            // Query with two terms that appear in multiple documents
            var results = repo.search("quick brown", 10);

            // Check results are non-empty and contain expected locators
            check(!results.isEmpty(), "expected hits for 'quick brown'");
            List<String> locators = results.stream()
                .map(m -> m.get("locator").toString())
                .collect(Collectors.toList());
            // All three documents contain at least one of the terms
            Path d1Real = d1.toRealPath();
            Path d2Real = d2.toRealPath();
            Path d3Real = d3.toRealPath();
            check(locators.contains(d1Real.toString()), "doc1 should appear");
            check(locators.contains(d2Real.toString()), "doc2 should appear");
            // doc3 contains "lazy" but not "quick" or "brown" – it may still appear due to BM25? Actually "lazy" is not in query, so doc3 should not appear.
            // But our query is "quick brown", so doc3 should not be returned.
            check(!locators.contains(d3Real.toString()), "doc3 should not appear for 'quick brown'");

            // Verify bucket opens: with a single segment, should be exactly 1.
            long opens = NativeCorpus.bucketFileOpens.get();
            check(opens == 1, "expected 1 bucket open for single-segment query, got " + opens);

            // Second query: single term "cat" (only in doc3)
            NativeCorpus.resetBucketFileOpens();
            var results2 = repo.search("cat", 10);
            check(results2.size() == 1, "expected exactly one hit for 'cat'");
            check(results2.get(0).get("locator").toString().equals(d3Real.toString()), "doc3 should be the only hit");
            opens = NativeCorpus.bucketFileOpens.get();
            check(opens == 1, "expected 1 bucket open for 'cat', got " + opens);

            // Third query: term that does not exist
            NativeCorpus.resetBucketFileOpens();
            var results3 = repo.search("nonexistent", 10);
            check(results3.isEmpty(), "expected no hits for nonexistent term");
            opens = NativeCorpus.bucketFileOpens.get();
            // Even with no hits, the bucket file is opened once (to check the Bloom filter or scan)
            // The current implementation opens the bucket file for each segment that might contain the term.
            // Since the Bloom filter may say "might contain" for a nonexistent term, it will open the bucket.
            // So opens should be 1 (single segment).
            check(opens == 1, "expected 1 bucket open for nonexistent term, got " + opens);

            System.out.println("All checks passed.");
        } finally {
            // Cleanup
            try { Files.walk(temp).sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} }); } catch (Exception ignored) {}
        }
    }
}
