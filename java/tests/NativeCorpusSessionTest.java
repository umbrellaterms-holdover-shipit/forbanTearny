package tests;

import capabilities.NativeCorpusSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Standalone test fixture for NativeCorpusSession progress, cancellation and lifetime.
 * No JUnit, no external dependencies. Uses a temporary corpus directory.
 */
public final class NativeCorpusSessionTest {

    private static final long TIMEOUT_MS = 5000;
    private static final long POLL_INTERVAL_MS = 50;

    private static int failures = 0;
    private static Path tempDir; // shared temporary directory for all tests

    public static void main(String[] args) throws Exception {
        // Prepare a temporary corpus with a few files
        Path dir = Files.createTempDirectory("native-corpus-test-");
        tempDir = dir; // assign static field
        try {
            // Set user.home to tempDir so defaultPath() uses it
            String originalUserHome = System.getProperty("user.home");
            System.setProperty("user.home", tempDir.toString());

            // Create a few small text files
            Files.createDirectories(tempDir.resolve("sources"));
            Files.writeString(tempDir.resolve("sources").resolve("a.txt"), "hello world");
            Files.writeString(tempDir.resolve("sources").resolve("b.txt"), "foo bar baz");

            // Run tests
            testStartAndCompletion();
            testCancelDuringScan();
            testOverlappingScanThrows();
            testNonblockingClose();
            testOptimizeCompletion();
            testCancelOptimize();
            testNoStaleRunningAfterCompletion();
            testClearPendingAfterCancel();

            // Restore original user.home
            System.setProperty("user.home", originalUserHome);

            if (failures == 0) {
                System.out.println("ALL TESTS PASSED");
            } else {
                System.out.println("FAILURES: " + failures);
                System.exit(1);
            }
        } finally {
            // Cleanup temp directory
            deleteRecursively(tempDir);
        }
    }

    // ---------------------------------------------------------------
    // Test methods
    // ---------------------------------------------------------------

    private static void testStartAndCompletion() throws InterruptedException {
        System.out.print("testStartAndCompletion ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            Map<String, Object> progress = session.start(tempDir.toString());
            checkProgressRunning(progress, true, "start should return running=true");
            progress = waitForCompletion(session, TIMEOUT_MS);
            checkProgressRunning(progress, false, "after completion running=false");
            checkOutcome(progress, "completed", "scan should complete successfully");
            // Verify progress fields exist
            checkField(progress, "mode", "scan");
            checkField(progress, "found", 2); // two files
            checkField(progress, "indexed", 2);
            checkField(progress, "errors", 0);
        }
        System.out.println("PASS");
    }

    private static void testCancelDuringScan() throws InterruptedException {
        System.out.print("testCancelDuringScan ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            Map<String, Object> progress = session.start(tempDir.toString());
            checkProgressRunning(progress, true, "start should return running=true");
            // Let it start scanning, then cancel
            Thread.sleep(100);
            session.stop();
            progress = waitForOutcome(session, TIMEOUT_MS);
            checkProgressRunning(progress, false, "after cancel running=false");
            checkOutcome(progress, "cancelled", "cancel should produce cancelled outcome");
        }
        System.out.println("PASS");
    }

    private static void testOverlappingScanThrows() throws InterruptedException {
        System.out.print("testOverlappingScanThrows ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            session.start(tempDir.toString());
            try {
                session.start(tempDir.toString());
                System.out.println("FAIL: overlapping start did not throw");
                failures++;
            } catch (IllegalStateException e) {
                // expected
            }
            // Also test optimize while scan running
            try {
                session.optimize();
                System.out.println("FAIL: overlapping optimize did not throw");
                failures++;
            } catch (IllegalStateException e) {
                // expected
            }
            // Wait for completion to avoid thread leak
            waitForCompletion(session, TIMEOUT_MS);
        }
        System.out.println("PASS");
    }

    private static void testNonblockingClose() throws InterruptedException {
        System.out.print("testNonblockingClose ... ");
        NativeCorpusSession session = new NativeCorpusSession();
        session.start(tempDir.toString());
        long start = System.currentTimeMillis();
        session.close(); // should return immediately
        long elapsed = System.currentTimeMillis() - start;
        if (elapsed > 500) {
            System.out.println("FAIL: close took too long (" + elapsed + "ms)");
            failures++;
        } else {
            // Verify that the session is closed (cancel flag set)
            // The thread may still be running but will stop soon
            // We can check that progress eventually shows cancellation
            Map<String, Object> progress = waitForOutcome(session, TIMEOUT_MS);
            checkOutcome(progress, "cancelled", "close should lead to cancellation");
        }
        System.out.println("PASS");
    }

    private static void testOptimizeCompletion() throws InterruptedException {
        System.out.print("testOptimizeCompletion ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            // First do a scan to populate the store
            session.start(tempDir.toString());
            waitForCompletion(session, TIMEOUT_MS);

            // Now optimize
            Map<String, Object> progress = session.optimize();
            checkProgressRunning(progress, true, "optimize should return running=true");
            progress = waitForCompletion(session, TIMEOUT_MS);
            checkProgressRunning(progress, false, "after optimize completion running=false");
            checkOutcome(progress, "completed", "optimize should complete successfully");
            checkField(progress, "mode", "optimize");
        }
        System.out.println("PASS");
    }

    private static void testCancelOptimize() throws InterruptedException {
        System.out.print("testCancelOptimize ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            // First scan to populate
            session.start(tempDir.toString());
            waitForCompletion(session, TIMEOUT_MS);

            // Start optimize and cancel quickly
            session.optimize();
            Thread.sleep(50);
            session.stop();
            Map<String, Object> progress = waitForOutcome(session, TIMEOUT_MS);
            checkProgressRunning(progress, false, "after cancel optimize running=false");
            checkOutcome(progress, "cancelled", "cancel optimize should produce cancelled");
        }
        System.out.println("PASS");
    }

    private static void testNoStaleRunningAfterCompletion() throws InterruptedException {
        System.out.print("testNoStaleRunningAfterCompletion ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            session.start(tempDir.toString());
            waitForCompletion(session, TIMEOUT_MS);
            Map<String, Object> progress = session.progress();
            if (Boolean.TRUE.equals(progress.get("running"))) {
                System.out.println("FAIL: running flag still true after completion");
                failures++;
            }
            // Start another scan to ensure it's allowed
            session.start(tempDir.toString());
            waitForCompletion(session, TIMEOUT_MS);
            progress = session.progress();
            if (Boolean.TRUE.equals(progress.get("running"))) {
                System.out.println("FAIL: running flag still true after second completion");
                failures++;
            }
        }
        System.out.println("PASS");
    }

    private static void testClearPendingAfterCancel() throws InterruptedException {
        System.out.print("testClearPendingAfterCancel ... ");
        try (NativeCorpusSession session = new NativeCorpusSession()) {
            session.start(tempDir.toString());
            Thread.sleep(50);
            session.stop();
            // Wait a bit for cancellation to be processed
            Thread.sleep(200);
            Map<String, Object> progress = session.progress();
            // Should have outcome cancelled, running false, and no stale fields
            if (Boolean.TRUE.equals(progress.get("running"))) {
                System.out.println("FAIL: running still true after cancel");
                failures++;
            }
            if (!"cancelled".equals(progress.get("outcome"))) {
                System.out.println("FAIL: outcome not cancelled after stop: " + progress.get("outcome"));
                failures++;
            }
            // Ensure that the progress map does not contain raw paths (telemetry check)
            for (String key : progress.keySet()) {
                if (key.contains("path") || key.contains("file")) {
                    System.out.println("FAIL: progress contains raw path key: " + key);
                    failures++;
                }
            }
        }
        System.out.println("PASS");
    }

    // ---------------------------------------------------------------
    // Helper methods
    // ---------------------------------------------------------------

    private static void checkProgressRunning(Map<String, Object> progress, boolean expected, String msg) {
        Boolean running = (Boolean) progress.get("running");
        if (running == null || running != expected) {
            System.out.println("FAIL: " + msg + " (running=" + running + ")");
            failures++;
        }
    }

    private static void checkOutcome(Map<String, Object> progress, String expected, String msg) {
        String outcome = (String) progress.get("outcome");
        if (!expected.equals(outcome)) {
            System.out.println("FAIL: " + msg + " (outcome=" + outcome + ")");
            failures++;
        }
    }

    private static void checkField(Map<String, Object> progress, String key, Object expected) {
        Object value = progress.get(key);
        if (!expected.equals(value)) {
            System.out.println("FAIL: field " + key + " expected " + expected + " but got " + value);
            failures++;
        }
    }

    private static Map<String, Object> waitForCompletion(NativeCorpusSession session, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> p = session.progress();
            if (Boolean.FALSE.equals(p.get("running"))) {
                return p;
            }
            Thread.sleep(POLL_INTERVAL_MS);
        }
        System.out.println("FAIL: timeout waiting for completion");
        failures++;
        return session.progress();
    }

    private static Map<String, Object> waitForOutcome(NativeCorpusSession session, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> p = session.progress();
            if (p.containsKey("outcome")) {
                return p;
            }
            Thread.sleep(POLL_INTERVAL_MS);
        }
        System.out.println("FAIL: timeout waiting for outcome");
        failures++;
        return session.progress();
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (Files.exists(dir)) {
            Files.walk(dir)
                .sorted((a, b) -> b.compareTo(a)) // delete children first
                .forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
        }
    }
}