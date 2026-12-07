package capabilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Tests for offline thought exploration: selecting two source-backed fragments
 * from separate parents with deterministic seeds, returning candidate prompts
 * and visible ancestry, distinguishing juxtaposition from generated third idea.
 *
 * <p>All tests are standalone main-fixture style with explicit checks.
 * No JUnit, no paid API calls, no personal data, no automatic downloads.
 * Uses a real NativeCorpus backed by a temporary directory with known text files.
 * This avoids the need to subclass the final NativeCorpus class.</p>
 *
 * <p>Design: Each test creates a temporary directory, writes text files organised
 * by source subdirectory, scans them into a NativeCorpus, runs the exploration,
 * and then cleans up.  The document list is kept separately for assertions.</p>
 */
public final class ThoughtExplorationTest {

    // -----------------------------------------------------------------------
    // Helper: deterministic genome (SHA-256 of a string)
    // -----------------------------------------------------------------------
    private static byte[] genomeFromString(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(s.getBytes(StandardCharsets.UTF_8));
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    // -----------------------------------------------------------------------
    // Helper: create a temporary corpus from a list of documents.
    // Each document is a map with "source" and "text" keys.
    // Files are written to subdirectories named after the source.
    // Returns a pair (NativeCorpus, List<Map<String,Object>>) via a simple holder.
    // -----------------------------------------------------------------------
    private static final class CorpusSetup implements AutoCloseable {
        final NativeCorpus corpus;
        final List<Map<String, Object>> documents;
        final Path tempDir;

        CorpusSetup(List<Map<String, Object>> docs) throws IOException {
            this.tempDir = Files.createTempDirectory("thoughtExplorationTest");
            this.documents = new ArrayList<>();
            // Write each document as a separate file under a source subdirectory
            for (Map<String, Object> doc : docs) {
                String source = (String) doc.get("source");
                String text = (String) doc.get("text");
                Path sourceDir = tempDir.resolve(source);
                Files.createDirectories(sourceDir);
                // Use a unique filename to avoid collisions
                String filename = "doc_" + doc.get("id") + ".txt";
                Path file = sourceDir.resolve(filename);
                Files.writeString(file, text, StandardCharsets.UTF_8);
                // Keep a copy for assertions
                Map<String, Object> copy = new LinkedHashMap<>(doc);
                copy.put("file", file.toString());
                this.documents.add(copy);
            }
            // Create NativeCorpus pointing to the temporary directory
            this.corpus = new NativeCorpus(tempDir);
            // Scan the directory to index the files
            corpus.scan(tempDir, ignored -> {}, () -> false);
        }

        @Override
        public void close() throws IOException {
            // Recursively delete the temporary directory
            Files.walkFileTree(tempDir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    // -----------------------------------------------------------------------
    // Helper: build a standard corpus with three sources
    // -----------------------------------------------------------------------
    private static CorpusSetup makeStandardCorpus() throws IOException {
        List<Map<String, Object>> docs = new ArrayList<>();
        // Source A documents
        docs.add(Map.of("id", "doc1", "source", "sourceA", "text", "The quick brown fox jumps over the lazy dog"));
        docs.add(Map.of("id", "doc2", "source", "sourceA", "text", "A journey of a thousand miles begins with a single step"));
        // Source B documents
        docs.add(Map.of("id", "doc3", "source", "sourceB", "text", "To be or not to be that is the question"));
        docs.add(Map.of("id", "doc4", "source", "sourceB", "text", "All that glitters is not gold"));
        // Source C (for third idea)
        docs.add(Map.of("id", "doc5", "source", "sourceC", "text", "The only thing we have to fear is fear itself"));
        docs.add(Map.of("id", "doc6", "source", "sourceC", "text", "Ask not what your country can do for you"));
        return new CorpusSetup(docs);
    }

    // -----------------------------------------------------------------------
    // Test: basic exploration returns two fragments from separate sources
    // -----------------------------------------------------------------------
    public static boolean testBasicExploration() throws IOException {
        try (CorpusSetup setup = makeStandardCorpus()) {
            byte[] genome = genomeFromString("test-seed-1");
            String passage = "quick brown journey thousand miles";

            ThoughtExploration.ExplorationResult result =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);

            // Must not be exhausted
            if (result.isExhausted()) {
                System.out.println("FAIL testBasicExploration: result is exhausted");
                return false;
            }

            // Must have two fragments
            if (result.fragmentA() == null || result.fragmentB() == null) {
                System.out.println("FAIL testBasicExploration: missing fragment");
                return false;
            }

            // Fragments must be from different sources
            String srcA = result.sourceA();
            String srcB = result.sourceB();
            if (srcA == null || srcB == null || srcA.equals(srcB)) {
                System.out.println("FAIL testBasicExploration: sources not distinct: " + srcA + " vs " + srcB);
                return false;
            }

            // Must have three candidate prompts (A, B, juxtaposition)
            if (result.candidatePrompts().size() != 3) {
                System.out.println("FAIL testBasicExploration: expected 3 prompts, got " + result.candidatePrompts().size());
                return false;
            }

            // Juxtaposition should be concatenation of both texts
            String expectedJux = result.fragmentA().originalText() + " " + result.fragmentB().originalText();
            if (!result.candidatePrompts().get(2).equals(expectedJux)) {
                System.out.println("FAIL testBasicExploration: juxtaposition mismatch");
                return false;
            }

            // Generated third idea may be present (optional)
            // It should be from a source different from both fragments (if present)
            if (result.generatedThirdIdea().isPresent()) {
                String thirdSrc = result.generatedThirdIdeaSource();
                if (thirdSrc == null || thirdSrc.equals(srcA) || thirdSrc.equals(srcB)) {
                    System.out.println("FAIL testBasicExploration: third idea source should differ from both fragments");
                    return false;
                }
            }

            System.out.println("PASS testBasicExploration");
            return true;
        }
    }

    // -----------------------------------------------------------------------
    // Test: replay with same genome and corpus yields identical results
    // -----------------------------------------------------------------------
    public static boolean testReplayDeterminism() throws IOException {
        try (CorpusSetup setup = makeStandardCorpus()) {
            byte[] genome = genomeFromString("replay-seed");
            String passage = "fear question gold";

            ThoughtExploration.ExplorationResult r1 =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);
            ThoughtExploration.ExplorationResult r2 =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);

            // Compare fragment texts and sources
            if (!r1.fragmentA().originalText().equals(r2.fragmentA().originalText())) {
                System.out.println("FAIL testReplayDeterminism: fragmentA text differs");
                return false;
            }
            if (!r1.fragmentB().originalText().equals(r2.fragmentB().originalText())) {
                System.out.println("FAIL testReplayDeterminism: fragmentB text differs");
                return false;
            }
            if (!r1.sourceA().equals(r2.sourceA())) {
                System.out.println("FAIL testReplayDeterminism: sourceA differs");
                return false;
            }
            if (!r1.sourceB().equals(r2.sourceB())) {
                System.out.println("FAIL testReplayDeterminism: sourceB differs");
                return false;
            }
            // Candidate prompts should match
            if (!r1.candidatePrompts().equals(r2.candidatePrompts())) {
                System.out.println("FAIL testReplayDeterminism: candidate prompts differ");
                return false;
            }
            // Generated third idea should match (both present or both absent, same content)
            if (r1.generatedThirdIdea().isPresent() != r2.generatedThirdIdea().isPresent()) {
                System.out.println("FAIL testReplayDeterminism: third idea presence differs");
                return false;
            }
            if (r1.generatedThirdIdea().isPresent()) {
                if (!r1.generatedThirdIdea().get().originalText().equals(
                        r2.generatedThirdIdea().get().originalText())) {
                    System.out.println("FAIL testReplayDeterminism: third idea text differs");
                    return false;
                }
            }

            System.out.println("PASS testReplayDeterminism");
            return true;
        }
    }

    // -----------------------------------------------------------------------
    // Test: source integrity — fragments carry correct source metadata
    // -----------------------------------------------------------------------
    public static boolean testSourceIntegrity() throws IOException {
        try (CorpusSetup setup = makeStandardCorpus()) {
            byte[] genome = genomeFromString("source-integrity");
            String passage = "glitters fear step";

            ThoughtExploration.ExplorationResult result =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);

            if (result.isExhausted()) {
                System.out.println("FAIL testSourceIntegrity: exhausted");
                return false;
            }

            // Verify that fragment sources match the documents in corpus
            String srcA = result.sourceA();
            String srcB = result.sourceB();
            if (srcA == null || srcB == null) {
                System.out.println("FAIL testSourceIntegrity: null source");
                return false;
            }

            // Fragment texts should be from documents with matching source
            boolean foundA = false, foundB = false;
            for (Map<String, Object> doc : setup.documents) {
                String text = (String) doc.get("text");
                String src = (String) doc.get("source");
                if (text.equals(result.fragmentA().originalText()) && src.equals(srcA)) {
                    foundA = true;
                }
                if (text.equals(result.fragmentB().originalText()) && src.equals(srcB)) {
                    foundB = true;
                }
            }
            if (!foundA) {
                System.out.println("FAIL testSourceIntegrity: fragmentA not found with source " + srcA);
                return false;
            }
            if (!foundB) {
                System.out.println("FAIL testSourceIntegrity: fragmentB not found with source " + srcB);
                return false;
            }

            System.out.println("PASS testSourceIntegrity");
            return true;
        }
    }

    // -----------------------------------------------------------------------
    // Test: exhausted search when corpus has fewer than 2 distinct sources
    // -----------------------------------------------------------------------
    public static boolean testExhaustedSearch() throws IOException {
        // Corpus with only one source
        List<Map<String, Object>> singleSourceDocs = new ArrayList<>();
        singleSourceDocs.add(Map.of("id", "d1", "source", "onlySource", "text", "alpha beta gamma"));
        singleSourceDocs.add(Map.of("id", "d2", "source", "onlySource", "text", "delta epsilon zeta"));
        try (CorpusSetup setup = new CorpusSetup(singleSourceDocs)) {
            byte[] genome = genomeFromString("exhausted-test");
            String passage = "alpha delta";

            ThoughtExploration.ExplorationResult result =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);

            if (!result.isExhausted()) {
                System.out.println("FAIL testExhaustedSearch: should be exhausted with single source");
                return false;
            }
        }

        // Also test empty corpus
        List<Map<String, Object>> emptyDocs = List.of();
        try (CorpusSetup emptySetup = new CorpusSetup(emptyDocs)) {
            byte[] genome = genomeFromString("exhausted-test");
            String passage = "alpha delta";

            ThoughtExploration.ExplorationResult result =
                ThoughtExploration.explore(emptySetup.corpus, genome, passage, 10);

            if (!result.isExhausted()) {
                System.out.println("FAIL testExhaustedSearch: should be exhausted with empty corpus");
                return false;
            }
        }

        System.out.println("PASS testExhaustedSearch");
        return true;
    }

    // -----------------------------------------------------------------------
    // Test: juxtaposition is distinct from generated third idea
    // -----------------------------------------------------------------------
    public static boolean testJuxtapositionVsGenerated() throws IOException {
        try (CorpusSetup setup = makeStandardCorpus()) {
            byte[] genome = genomeFromString("jux-vs-gen");
            String passage = "fear gold journey";

            ThoughtExploration.ExplorationResult result =
                ThoughtExploration.explore(setup.corpus, genome, passage, 10);

            if (result.isExhausted()) {
                System.out.println("FAIL testJuxtapositionVsGenerated: exhausted");
                return false;
            }

            // Juxtaposition is the third candidate prompt
            String juxtaposition = result.candidatePrompts().get(2);

            // Generated third idea (if present) must be different from juxtaposition
            if (result.generatedThirdIdea().isPresent()) {
                String thirdText = result.generatedThirdIdea().get().originalText();
                if (thirdText.equals(juxtaposition)) {
                    System.out.println("FAIL testJuxtapositionVsGenerated: third idea equals juxtaposition");
                    return false;
                }
                // The third idea should be an actual corpus fragment, not a concatenation
                boolean foundInCorpus = false;
                for (Map<String, Object> doc : setup.documents) {
                    if (doc.get("text").equals(thirdText)) {
                        foundInCorpus = true;
                        break;
                    }
                }
                if (!foundInCorpus) {
                    System.out.println("FAIL testJuxtapositionVsGenerated: third idea not found in corpus");
                    return false;
                }
            }

            System.out.println("PASS testJuxtapositionVsGenerated");
            return true;
        }
    }

    // -----------------------------------------------------------------------
    // Main: run all tests
    // -----------------------------------------------------------------------
    public static void main(String[] args) throws IOException {
        boolean allPass = true;
        allPass &= testBasicExploration();
        allPass &= testReplayDeterminism();
        allPass &= testSourceIntegrity();
        allPass &= testExhaustedSearch();
        allPass &= testJuxtapositionVsGenerated();

        if (allPass) {
            System.out.println("\nAll tests PASSED");
        } else {
            System.out.println("\nSome tests FAILED");
            System.exit(1);
        }
    }
}
