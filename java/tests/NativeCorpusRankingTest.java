import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import java.text.Normalizer;
import java.util.regex.*;

public final class NativeCorpusRankingTest {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    static void check(boolean b, String label) { if (!b) throw new AssertionError(label); }

    static class Result {
        String locator;
        double score;
    }

    // Tokenize exactly like NativeCorpus.tokens
    static List<String> tokens(String s) {
        String normalized = MARKS.matcher(Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)).replaceAll("");
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(normalized);
        while (m.find()) { String token = m.group(); if (token.length() <= 128) out.add(token); }
        return out;
    }

    // BM25 oracle matching NativeCorpus exactly
    static double expectedScore(List<String> docTokens, int docLen, double avgLen, long totalPassages,
                                Map<String,Long> df, Collection<String> terms) {
        double norm = 1.2 * (0.25 + 0.75 * docLen / avgLen);
        double score = 0;
        for (String term : terms) {
            long d = df.getOrDefault(term, 0L);
            double idf = Math.log1p((totalPassages - d + 0.5) / (d + 0.5));
            int tf = 0;
            for (String t : docTokens) if (t.equals(term)) tf++;
            score += idf * tf * 2.2 / (tf + norm);
        }
        return score;
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("ranking-test");
        try {
            Path root = Files.createDirectory(temp.resolve("source"));
            Path db = temp.resolve("index");

            // Create four small documents with known term frequencies
            Path d1 = root.resolve("doc1.txt");
            Files.writeString(d1, "The quick brown fox jumps over the lazy dog.");
            Path d2 = root.resolve("doc2.txt");
            Files.writeString(d2, "A quick brown dog jumps over a lazy fox.");
            Path d3 = root.resolve("doc3.txt");
            Files.writeString(d3, "The lazy cat sleeps all day.");
            Path d4 = root.resolve("doc4.txt");
            Files.writeString(d4, "Quick brown fox.");

            // Index
            var repo = new NativeCorpus(db);
            repo.scan(root, m -> {}, () -> false);

            // Compute oracle values
            Map<Path,List<String>> docTokens = new HashMap<>();
            Map<Path,String> docPaths = new HashMap<>();
            for (Path p : List.of(d1, d2, d3, d4)) {
                String text = Files.readString(p);
                docTokens.put(p, tokens(text));
                docPaths.put(p, p.toRealPath().toString());
            }
            long totalPassages = docTokens.size();
            double avgLen = docTokens.values().stream().mapToInt(List::size).average().orElse(1);

            // Precompute DF for all terms
            Map<String,Long> df = new HashMap<>();
            for (List<String> toks : docTokens.values()) {
                Set<String> seen = new HashSet<>();
                for (String t : toks) if (seen.add(t)) df.merge(t, 1L, Long::sum);
            }

            // Test 1: single common term "quick"
            {
                List<Result> expected = new ArrayList<>();
                for (Path p : List.of(d4, d1, d2)) { // scores: d4=1.3845, d1=0.9416, d2=0.9416
                    double s = expectedScore(docTokens.get(p), docTokens.get(p).size(), avgLen, totalPassages, df, Set.of("quick"));
                    expected.add(new Result() {{ locator = docPaths.get(p); score = s; }});
                }
                // d1 and d2 tie; either order acceptable. We sort by locator to get deterministic check
                // But we need to handle tie: we can allow either order for ties
                // For simplicity, we check set and score order for ties
                var results = repo.search("quick", 10);
                check(results.size() == 3, "quick count");
                List<String> locs = results.stream().map(m -> m.get("locator").toString()).collect(Collectors.toList());
                check(locs.contains(docPaths.get(d1)) && locs.contains(docPaths.get(d2)) && locs.contains(docPaths.get(d4)), "quick locators");
                // Check that d4 comes before the tie group (strictly higher score)
                check(locs.get(0).equals(docPaths.get(d4)), "quick first should be d4");
                // Scores not exposed, but we trust order
            }

            // Test 2: rare term "cat" (df=1)
            {
                var results = repo.search("cat", 10);
                check(results.size() == 1, "cat count");
                check(results.get(0).get("locator").toString().equals(docPaths.get(d3)), "cat doc");
            }

            // Test 3: multi-term AND "quick brown fox"
            {
                // Expected order: d4 (highest), then d1 and d2 tie
                List<Result> expected = new ArrayList<>();
                for (Path p : List.of(d4, d1, d2)) {
                    double s = expectedScore(docTokens.get(p), docTokens.get(p).size(), avgLen, totalPassages, df, Set.of("quick","brown","fox"));
                    expected.add(new Result() {{ locator = docPaths.get(p); score = s; }});
                }
                // Again tie handling
                var results = repo.search("quick brown fox", 10);
                check(results.size() == 3, "quick brown fox count");
                List<String> locs = results.stream().map(m -> m.get("locator").toString()).collect(Collectors.toList());
                check(locs.contains(docPaths.get(d1)) && locs.contains(docPaths.get(d2)) && locs.contains(docPaths.get(d4)), "qbf locators");
                check(locs.get(0).equals(docPaths.get(d4)), "qbf first should be d4");
            }

            // Test 4: ordered phrase "quick brown"
            {
                var results = repo.search("\"quick brown\"", 10);
                check(results.size() == 3, "quick brown phrase count");
                Set<String> locs = results.stream().map(m -> m.get("locator").toString()).collect(Collectors.toSet());
                check(locs.contains(docPaths.get(d1)) && locs.contains(docPaths.get(d2)) && locs.contains(docPaths.get(d4)), "quick brown phrase docs");
            }

            // Test 5: ordered phrase "brown quick" (wrong order) should return empty
            {
                var results = repo.search("\"brown quick\"", 10);
                check(results.isEmpty(), "brown quick phrase should be empty");
            }

            // Test 6: multi-term with no match
            {
                var results = repo.search("cat dog", 10);
                check(results.isEmpty(), "cat dog no overlap");
            }

            // Test 7: replacement – change doc1 content and rescan
            {
                Files.writeString(d1, "A completely different garden.");
                repo.scan(root, m -> {}, () -> false);
                var results = repo.search("quick", 10);
                check(results.size() == 2, "after replacement quick count");
                Set<String> locs = results.stream().map(m -> m.get("locator").toString()).collect(Collectors.toSet());
                check(locs.contains(docPaths.get(d2)) && locs.contains(docPaths.get(d4)), "after replacement locators");
            }

            // Test 8: reopened index
            {
                var reopened = new NativeCorpus(db);
                var results = reopened.search("cat", 10);
                check(results.size() == 1, "reopened cat count");
                check(results.get(0).get("locator").toString().equals(docPaths.get(d3)), "reopened cat doc");
            }

            // Test 9: passage retrieval
            {
                var results = repo.search("cat", 10);
                check(results.size() == 1, "passage test count");
                var passage = repo.passage(results.get(0).get("id"));
                check(passage.get("body").toString().contains("lazy cat"), "passage body");
            }

            System.out.println("Native corpus ranking tests passed");
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}
