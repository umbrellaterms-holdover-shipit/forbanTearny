package tests;

import capabilities.NativeLatestWork;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Deterministic latch-based fixture for NativeLatestWork.
 * Tests: stale-result suppression, queue bounding, cancellation, close behavior.
 */
public class NativeLatestWorkTest {
    public static void main(String[] args) throws Exception {
        testStaleResult();
        testQueueBounds();
        testCancellation();
        testCloseNeverBlocks();
        System.out.println("All NativeLatestWork tests passed.");
    }

    /**
     * Stale result: if a later submission completes before an earlier one,
     * the earlier completion must not be delivered to the consumer.
     */
    private static void testStaleResult() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch firstStart = new CountDownLatch(1);
        CountDownLatch secondDone = new CountDownLatch(1);
        AtomicInteger deliveryCount = new AtomicInteger(0);
        AtomicReference<String> delivered = new AtomicReference<>();

        // First submission: blocks until we release it
        queue.submit(() -> {
            firstStart.countDown();
            // Wait until second submission completes
            secondDone.await(5, TimeUnit.SECONDS);
            Thread.sleep(50);
            return "stale";
        }, v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        // Wait for first task to start
        assertLatch(firstStart, "first task did not start");

        // Second submission: completes immediately
        queue.submit(() -> "fresh", v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        // Allow first to finish
        secondDone.countDown();

        // Wait a bit for deliveries
        Thread.sleep(300);

        // Only the fresh result should have been delivered
        if (deliveryCount.get() != 1) {
            throw new AssertionError("Expected 1 delivery but got " + deliveryCount.get());
        }
        if (!"fresh".equals(delivered.get())) {
            throw new AssertionError("Expected 'fresh' but got '" + delivered.get() + "'");
        }

        queue.close();
    }

    /**
     * Queue bounds: only one worker thread, tasks execute sequentially.
     */
    private static void testQueueBounds() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch taskRunning = new CountDownLatch(1);
        CountDownLatch blocker = new CountDownLatch(1);
        AtomicInteger concurrent = new AtomicInteger(0);
        AtomicInteger maxConcurrent = new AtomicInteger(0);

        // First task blocks
        queue.submit(() -> {
            int cur = concurrent.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            taskRunning.countDown();
            blocker.await(5, TimeUnit.SECONDS);
            concurrent.decrementAndGet();
            return "first";
        }, v -> {});

        assertLatch(taskRunning, "first task did not start");

        // Submit second task (will be cancelled by third)
        queue.submit(() -> {
            int cur = concurrent.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            Thread.sleep(50);
            concurrent.decrementAndGet();
            return "second";
        }, v -> {});

        // Submit third task (cancels second, runs instead)
        queue.submit(() -> {
            int cur = concurrent.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            Thread.sleep(50);
            concurrent.decrementAndGet();
            return "third";
        }, v -> {});

        Thread.sleep(200);

        if (maxConcurrent.get() > 1) {
            throw new AssertionError("Expected max concurrent=1 but got " + maxConcurrent.get());
        }

        blocker.countDown();
        Thread.sleep(500);
        queue.close();
    }

    /**
     * Cancellation: submitting new task cancels previous running one.
     */
    private static void testCancellation() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch firstStarted = new CountDownLatch(1);
        AtomicBoolean firstCancelled = new AtomicBoolean(false);
        CountDownLatch firstCompleted = new CountDownLatch(1);

        queue.submit(() -> {
            firstStarted.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                firstCancelled.set(true);
                throw e;
            }
            firstCompleted.countDown();
            return "first";
        }, v -> {}, e -> {});

        assertLatch(firstStarted, "first task did not start");

        // Second submission cancels first
        queue.submit(() -> "second", v -> {});

        Thread.sleep(300);

        if (!firstCancelled.get()) {
            throw new AssertionError("First task was not cancelled");
        }

        queue.close();
    }

    /**
     * Close cancels pending/running work and never blocks.
     */
    private static void testCloseNeverBlocks() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch taskStarted = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean(false);

        queue.submit(() -> {
            taskStarted.countDown();
            try {
                Thread.sleep(10000);
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
            return "blocked";
        }, v -> {});

        assertLatch(taskStarted, "task did not start");

        long start = System.nanoTime();
        queue.close();
        long elapsed = System.nanoTime() - start;

        if (elapsed > 1_000_000_000L) {
            throw new AssertionError("close() blocked for " + (elapsed / 1_000_000) + "ms");
        }

        if (!interrupted.get()) {
            throw new AssertionError("Running task was not interrupted on close");
        }
    }

    private static void assertLatch(CountDownLatch latch, String message) throws Exception {
        if (!latch.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError(message);
        }
    }
}
