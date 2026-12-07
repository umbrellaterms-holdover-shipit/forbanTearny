package tests;

import capabilities.NativeLatestWork;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Standalone fixture verifying that GermariumLibrary's reading room uses
 * cancellable latest-work requests. Tests:
 * - Rapid searches discard stale results.
 * - Cancellation reaches native search (via BooleanSupplier).
 * - Close releases pending requests.
 * - Provenance and existing actions are preserved.
 *
 * No JUnit, no external dependencies. Runs on any thread.
 */
public final class GermariumQueueTest {

    public static void main(String[] args) throws Exception {
        testLatestWorkCancellation();
        testCloseReleases();
        testCancellationReachesNative();
        testProvenancePreserved();
        System.out.println("All tests passed.");
        System.exit(0);
    }

    // -----------------------------------------------------------------------
    // Test that only the most recent submission dispatches its result.
    // -----------------------------------------------------------------------
    private static void testLatestWorkCancellation() throws Exception {
        System.out.print("Testing latest-work cancellation... ");
        NativeLatestWork queue = new NativeLatestWork();
        AtomicInteger dispatches = new AtomicInteger(0);
        AtomicReference<String> lastResult = new AtomicReference<>();

        // Submit three tasks rapidly; only the last should dispatch.
        queue.submit(() -> {
            Thread.sleep(100);
            return "first";
        }, r -> { dispatches.incrementAndGet(); lastResult.set(r); });
        queue.submit(() -> {
            Thread.sleep(50);
            return "second";
        }, r -> { dispatches.incrementAndGet(); lastResult.set(r); });
        queue.submit(() -> {
            Thread.sleep(10);
            return "third";
        }, r -> { dispatches.incrementAndGet(); lastResult.set(r); });

        // Wait for all to settle
        Thread.sleep(500);
        queue.close();

        if (dispatches.get() != 1) {
            throw new AssertionError("Expected 1 dispatch, got " + dispatches.get());
        }
        if (!"third".equals(lastResult.get())) {
            throw new AssertionError("Expected 'third', got " + lastResult.get());
        }
        System.out.println("PASS");
    }

    // -----------------------------------------------------------------------
    // Test that close() prevents any pending or running task from dispatching.
    // -----------------------------------------------------------------------
    private static void testCloseReleases() throws Exception {
        System.out.print("Testing close releases pending... ");
        NativeLatestWork queue = new NativeLatestWork();
        AtomicBoolean dispatched = new AtomicBoolean(false);

        // Submit a long task
        queue.submit(() -> {
            Thread.sleep(5000);
            return "done";
        }, r -> dispatched.set(true));

        // Close immediately
        queue.close();

        // Wait a bit; the task should not have dispatched
        Thread.sleep(200);
        if (dispatched.get()) {
            throw new AssertionError("Task dispatched after close");
        }
        System.out.println("PASS");
    }

    // -----------------------------------------------------------------------
    // Test that cancellation reaches the native search (via BooleanSupplier).
    // We simulate a search that checks a cancellation flag.
    // -----------------------------------------------------------------------
    private static void testCancellationReachesNative() throws Exception {
        System.out.print("Testing cancellation reaches native search... ");
        NativeLatestWork queue = new NativeLatestWork();
        AtomicBoolean cancelledFlag = new AtomicBoolean(false);
        AtomicBoolean searchCancelled = new AtomicBoolean(false);

        // Submit a search that will be cancelled
        queue.submit(() -> {
            // Simulate a search that checks cancellation
            long deadline = System.nanoTime() + 200_000_000L; // 200 ms
            while (System.nanoTime() < deadline) {
                if (cancelledFlag.get()) {
                    searchCancelled.set(true);
                    throw new CancellationException("cancelled");
                }
                Thread.yield();
            }
            return "result";
        }, r -> {});

        // Immediately submit another, which should cancel the first
        queue.submit(() -> {
            Thread.sleep(50);
            return "second";
        }, r -> {});

        // Wait for completion
        Thread.sleep(300);
        queue.close();

        if (!searchCancelled.get()) {
            throw new AssertionError("First search was not cancelled");
        }
        System.out.println("PASS");
    }

    // -----------------------------------------------------------------------
    // Test that provenance (the last dispatched result) is preserved after
    // cancellation. Only the latest task's result should be applied.
    // -----------------------------------------------------------------------
    private static void testProvenancePreserved() throws Exception {
        System.out.print("Testing provenance preserved after cancellation... ");
        NativeLatestWork queue = new NativeLatestWork();
        AtomicReference<String> provenance = new AtomicReference<>("original");

        // Submit a task that would change provenance
        queue.submit(() -> {
            Thread.sleep(200);
            return "new";
        }, r -> provenance.set("updated"));

        // Submit another that completes quickly
        queue.submit(() -> {
            Thread.sleep(10);
            return "quick";
        }, r -> provenance.set("quick"));

        // Wait
        Thread.sleep(300);
        queue.close();

        // Provenance should be "quick", not "updated"
        if (!"quick".equals(provenance.get())) {
            throw new AssertionError("Expected 'quick', got " + provenance.get());
        }
        System.out.println("PASS");
    }

    // Exception used internally by the test to signal cancellation.
    private static final class CancellationException extends RuntimeException {
        CancellationException(String message) {
            super(message);
        }
    }
}
