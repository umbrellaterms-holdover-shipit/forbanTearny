import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import java.text.Normalizer;
import java.util.regex.*;

public final class NativeCorpusRankingTest {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern QUERY_PATTERN = Pattern.compile("\"([^\"]+)\"|([^\\s\"]+)");

    static void check(boolean b, String label) { if (!b) throw new AssertionError(label); }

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

    // Extract all terms from a query (including inside phrases)
    static List<String> queryTerms(String query) {
        List<String> terms = new ArrayList<>();
        Matcher m = QUERY_PATTERN.matcher(query);
        while (m.find()) {
            String group = m.group(1) != null ? m.group(1) : m.group(2);
            terms.addAll(tokens(group));
        }
        return terms;
    }

    // Check if document tokens contain the phrase as contiguous sequence
    static boolean containsPhrase(List<String> docTokens, List<String> phraseTokens) {
        if (phraseTokens.isEmpty()) return true;
        for (int i = 0; i <= docTokens.size() - phraseTokens.size(); i++) {
            boolean match = true;
            for (int j = 0; j < phraseTokens.size(); j++) {
                if (!docTokens.get(i + j).equals(phraseTokens.get(j))) { match = false; break; }
            }
            if (match) return true;
        }
        return false;
    }

    // Parse query into required terms (AND) and phrases
    static class QueryParts {
        List<String> requiredTerms = new ArrayList<>();
        List<List<String>> phrases = new ArrayList<>();
    }
    static QueryParts parseQuery(String query) {
        QueryParts parts = new QueryParts();
        Matcher m = QUERY_PATTERN.matcher(query);
        while (m.find()) {
            if (m.group(1) != null) {
                List<String> phraseTokens = tokens(m.group(1));
                if (!phraseTokens.isEmpty()) parts.phrases.add(phraseTokens);
            } else {
                parts.requiredTerms.addAll(tokens(m.group(2)));
            }
        }
        return parts;
    }

    // Check if a document matches the query
    static boolean matches(List<String> docTokens, QueryParts parts) {
        for (String term : parts.requiredTerms) {
            if (!docTokens.contains(term)) return false;
        }
        for (List<String> phrase : parts.phrases) {
            if (!containsPhrase(docTokens, phrase)) return false;
        }
        return true;
    }

    // Compute expected locators in order (score descending, tie broken by locator)
    static List<String> expectedLocators(List<String> docPaths, List<List<String>> docTokensList,
                                          double avgLen, long totalPassages, Map<String,Long> df,
                                          String query) {
        QueryParts parts = parseQuery(query);
        List<String> allTerms = queryTerms(query);
        List<Map.Entry<String,Double>> scored = new ArrayList<>();
        for (int i = 0; i < docPaths.size(); i++) {
            List<String> dt = docTokensList.get(i);
            if (matches(dt, parts)) {
                double score = expectedScore(dt, dt.size(), avgLen, totalPassages, df, allTerms);
                scored.add(Map.entry(docPaths.get(i), score));
            }
        }
        scored.sort((a, b) -> {
            int cmp = Double.compare(b.getValue(), a.getValue());
            if (cmp != 0) return cmp;
            return a.getKey().compareTo(b.getKey());
        });
        return scored.stream().map(Map.Entry::getKey).collect(Collectors.toList());
    }

    // Verify that search results match expected ranking
    static void verifyRanking(List<Map<String,Object>> results, List<String> expectedLocators,
                              List<Path> docPathsList, List<List<String>> docTokensList,
                              double avgLen, long totalPassages, Map<String,Long> df,
                              String query, NativeCorpus repo) throws Exception {
        check(results.size() == expectedLocators.size(), "result count mismatch for query: " + query);

        // Compute expected scores for each expected locator to determine tie groups
        List<String> allTerms = queryTerms(query);
        Map<String,Double> expectedScores = new HashMap<>();
        List<String> pathStrs = docPathsList.stream().map(Path::toString).collect(Collectors.toList());
        for (String loc : expectedLocators) {
            int idx = pathStrs.indexOf(loc);
            List<String> dt = docTokensList.get(idx);
            double score = expectedScore(dt, dt.size(), avgLen, totalPassages, df, allTerms);
            expectedScores.put(loc, score);
        }

        // Group expected locators by score (descending order)
        Map<Double, List<String>> scoreGroups = new TreeMap<>(Comparator.reverseOrder());
        for (String loc : expectedLocators) {
            double s = expectedScores.get(loc);
            scoreGroups.computeIfAbsent(s, k -> new ArrayList<>()).add(loc);
        }

        // Build actual locator list
        List<String> actualLocators = results.stream().map(m -> m.get("locator").toString()).collect(Collectors.toList());

        // Verify locator set
        Set<String> expectedSet = new HashSet<>(expectedLocators);
        Set<String> actualSet = new HashSet<>(actualLocators);
        check(expectedSet.equals(actualSet), "locator set mismatch for query: " + query);

        // Verify order by tie groups
        int pos = 0;
        for (Map.Entry<Double, List<String>> entry : scoreGroups.entrySet()) {
            List<String> group = entry.getValue();
            List<String> actualGroup = actualLocators.subList(pos, pos + group.size());
            Set<String> actualGroupSet = new HashSet<>(actualGroup);
            Set<String> expectedGroupSet = new HashSet<>(group);
            check(actualGroupSet.equals(expectedGroupSet), "tie group mismatch at position " + pos + " for query: " + query);
            pos += group.size();
        }

        // Verify passage retrieval for each result
        for (Map<String,Object> result : results) {
            String id = result.get("id").toString();
            Map<String,Object> passage = repo.passage(id);
            check(passage != null && passage.containsKey("body"), "passage retrieval failed for id: " + id);
            String locator = result.get("locator").toString();
            int idx = pathStrs.indexOf(locator);
            if (idx >= 0) {
                check(!passage.get("body").toString().isEmpty(), "passage body empty for " + locator);
            }
        }
    }

    // Recompute DF and average length from current document tokens
    static Map<String,Long> computeDF(List<List<String>> docTokensList) {
        Map<String,Long> df = new HashMap<>();
        for (List<String> toks : docTokensList) {
            Set<String> seen = new HashSet<>();
            for (String t : toks) if (seen.add(t)) df.merge(t, 1L, Long::sum);
        }
        return df;
    }

    // Helper to run a test case with current state
    private static void runTest(String query, String label,
                                List<String> docPaths, List<List<String>> docTokensList,
                                double avgLen, long totalPassages, Map<String,Long> df,
                                List<Path> docPathsList, NativeCorpus repo) throws Exception {
        List<String> expected = expectedLocators(docPaths, docTokensList, avgLen, totalPassages, df, query);
        var results = repo.search(query, 10);
        verifyRanking(results, expected, docPathsList, docTokensList, avgLen, totalPassages, df, query, repo);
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

            // Prepare document data
            List<Path> docPathsList = new ArrayList<>(List.of(d1, d2, d3, d4));
            List<String> docPaths = docPathsList.stream().map(Path::toString).collect(Collectors.toList());
            List<List<String>> docTokensList = new ArrayList<>();
            for (Path p : docPathsList) {
                String text = Files.readString(p);
                docTokensList.add(tokens(text));
            }
            long totalPassages = docTokensList.size();
            double avgLen = docTokensList.stream().mapToInt(List::size).average().orElse(1);
            Map<String,Long> df = computeDF(docTokensList);

            // Test 1: single common term "quick"
            runTest("quick", "single common term",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 2: rare term "cat" (df=1)
            runTest("cat", "rare term",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 3: multi-term AND "quick brown fox"
            runTest("quick brown fox", "multi-term AND",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 4: ordered phrase "quick brown"
            runTest("\"quick brown\"", "ordered phrase",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 5: ordered phrase "brown quick" (wrong order) should return empty
            runTest("\"brown quick\"", "wrong order phrase",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 6: multi-term with no overlap
            runTest("cat dog", "no overlap",
                    docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);

            // Test 7: replacement – change doc1 content and rescan
            {
                Files.writeString(d1, "A completely different garden.");
                repo.scan(root, m -> {}, () -> false);
                // Update document tokens for d1
                String newText = Files.readString(d1);
                docTokensList.set(0, tokens(newText));
                // Recompute oracle data
                df = computeDF(docTokensList);
                avgLen = docTokensList.stream().mapToInt(List::size).average().orElse(1);
                totalPassages = docTokensList.size();

                runTest("quick", "after replacement quick",
                        docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);
                runTest("garden", "after replacement garden",
                        docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, repo);
            }

            // Test 8: reopened index
            {
                var reopened = new NativeCorpus(db);
                runTest("cat", "reopened index",
                        docPaths, docTokensList, avgLen, totalPassages, df, docPathsList, reopened);
            }

            // Test 9: passage retrieval
            {
                var results = repo.search("cat", 10);
                check(results.size() == 1, "passage test count");
                var passage = repo.passage(results.get(0).get("id"));
                check(passage.get("body").toString().contains("lazy cat"), "passage body");
                check(results.get(0).get("locator").toString().equals(docPaths.get(2)), "passage locator");
            }

            // Test 10: deterministic tie handling
            {
                var results1 = repo.search("quick", 10);
                var results2 = repo.search("quick", 10);
                List<String> locs1 = results1.stream().map(m -> m.get("locator").toString()).collect(Collectors.toList());
                List<String> locs2 = results2.stream().map(m -> m.get("locator").toString()).collect(Collectors.toList());
                check(locs1.equals(locs2), "tie order should be deterministic");
            }

            System.out.println("Native corpus ranking tests passed");
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}