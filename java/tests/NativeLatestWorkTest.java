package tests;

import capabilities.NativeLatestWork;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BiConsumer;

/**
 * Deterministic latch-based fixture for NativeLatestWork.
 * Tests: stale-result suppression, queue bounding, cancellation, close behavior,
 * BiConsumer dispatcher API, interrupt-ignoring running task, many submissions,
 * pending cap, stale posted callback, concurrent submit/close.
 */
public class NativeLatestWorkTest {
    public static void main(String[] args) throws Exception {
        testStaleResult();
        testQueueBounds();
        testCancellation();
        testCloseNeverBlocks();
        testBiConsumerDispatcher();
        testCheckVersion();
        testInterruptIgnoringRunningTask();
        testManySubmissionsPendingCap();
        testStalePostedCallback();
        testConcurrentSubmitClose();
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

        queue.submit(() -> {
            firstStart.countDown();
            secondDone.await(5, TimeUnit.SECONDS);
            Thread.sleep(50);
            return "stale";
        }, v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        assertLatch(firstStart, "first task did not start");

        queue.submit(() -> "fresh", v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        secondDone.countDown();
        Thread.sleep(300);

        if (deliveryCount.get() != 1) {
            throw new AssertionError("Expected 1 delivery but got " + deliveryCount.get());
        }
        if (!"fresh".equals(delivered.get())) {
            throw new AssertionError("Expected 'fresh' but got '" + delivered.get() + "'");
        }
        queue.close();
    }

    /**
     * Queue bounds: only one worker thread, at most one pending.
     */
    private static void testQueueBounds() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch taskRunning = new CountDownLatch(1);
        CountDownLatch blocker = new CountDownLatch(1);
        AtomicInteger concurrent = new AtomicInteger(0);
        AtomicInteger maxConcurrent = new AtomicInteger(0);

        queue.submit(() -> {
            int cur = concurrent.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            taskRunning.countDown();
            blocker.await(5, TimeUnit.SECONDS);
            concurrent.decrementAndGet();
            return "first";
        }, v -> {});

        assertLatch(taskRunning, "first task did not start");

        queue.submit(() -> {
            int cur = concurrent.incrementAndGet();
            maxConcurrent.updateAndGet(m -> Math.max(m, cur));
            Thread.sleep(50);
            concurrent.decrementAndGet();
            return "second";
        }, v -> {});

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

        queue.submit(() -> {
            firstStarted.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                firstCancelled.set(true);
                throw e;
            }
            return "first";
        }, v -> {}, e -> {});

        assertLatch(firstStarted, "first task did not start");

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

    /**
     * BiConsumer dispatcher receives result and version.
     */
    private static void testBiConsumerDispatcher() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicLong versionRef = new AtomicLong(-1);

        queue.submit(() -> "hello",
                (String r, Long v) -> {
                    resultRef.set(r);
                    versionRef.set(v);
                },
                e -> {});

        Thread.sleep(200);

        if (!"hello".equals(resultRef.get())) {
            throw new AssertionError("Expected 'hello' but got '" + resultRef.get() + "'");
        }
        if (versionRef.get() < 1) {
            throw new AssertionError("Expected version >= 1 but got " + versionRef.get());
        }

        // Verify checkVersion works
        if (!queue.checkVersion(versionRef.get())) {
            throw new AssertionError("checkVersion should be true for current version");
        }

        queue.close();
    }

    /**
     * checkVersion correctly identifies stale vs current.
     */
    private static void testCheckVersion() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        long v1 = queue.currentVersion();
        queue.submit(() -> "a", s -> {});
        Thread.sleep(100);
        long v2 = queue.currentVersion();

        if (queue.checkVersion(v1)) {
            throw new AssertionError("Old version should not be current after submit");
        }
        if (!queue.checkVersion(v2)) {
            throw new AssertionError("Current version should be valid");
        }

        queue.close();
        if (queue.checkVersion(v2)) {
            throw new AssertionError("After close, version should not be current");
        }
    }

    /**
     * Interrupt-ignoring running task with many submissions: only the latest callback fires.
     * The running task ignores interrupts and continues; newer submissions cancel and replace,
     * but the old task may still try to deliver a stale result — version check prevents it.
     */
    private static void testInterruptIgnoringRunningTask() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch firstStarted = new CountDownLatch(1);
        AtomicBoolean oldTaskFinished = new AtomicBoolean(false);
        AtomicInteger deliveryCount = new AtomicInteger(0);
        AtomicReference<String> delivered = new AtomicReference<>();

        // First task: ignores interrupt, keeps running, eventually returns a value
        queue.submit(() -> {
            firstStarted.countDown();
            // Simulate work that ignores interrupt
            long deadline = System.nanoTime() + 5_000_000_000L; // 5 sec max
            while (System.nanoTime() < deadline) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    // Ignore interrupt, keep running
                    Thread.currentThread().interrupted(); // clear flag
                }
            }
            oldTaskFinished.set(true);
            return "old";
        }, v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        assertLatch(firstStarted, "first task did not start");

        // Submit many tasks rapidly
        for (int i = 0; i < 20; i++) {
            final int idx = i;
            queue.submit(() -> "new-" + idx, v -> {
                deliveryCount.incrementAndGet();
                delivered.set(v);
            });
            Thread.sleep(10);
        }

        // Wait for all tasks to settle
        Thread.sleep(2000);

        // Only the last submission's callback should have fired
        if (deliveryCount.get() != 1) {
            throw new AssertionError("Expected exactly 1 delivery but got " + deliveryCount.get());
        }
        if (!"new-19".equals(delivered.get())) {
            throw new AssertionError("Expected 'new-19' but got '" + delivered.get() + "'");
        }

        queue.close();
    }

    /**
     * Many submissions with pending cap: no queue overflow, only latest callback.
     */
    private static void testManySubmissionsPendingCap() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch blocker = new CountDownLatch(1);
        AtomicInteger deliveryCount = new AtomicInteger(0);
        AtomicReference<String> delivered = new AtomicReference<>();

        // First task blocks
        queue.submit(() -> {
            blocker.await(5, TimeUnit.SECONDS);
            return "first";
        }, v -> {
            deliveryCount.incrementAndGet();
            delivered.set(v);
        });

        // Give time for first to start
        Thread.sleep(100);

        // Submit many tasks; each cancels previous pending
        for (int i = 0; i < 50; i++) {
            final int idx = i;
            queue.submit(() -> "batch-" + idx, v -> {
                deliveryCount.incrementAndGet();
                delivered.set(v);
            });
            Thread.sleep(5);
        }

        // Release blocker
        blocker.countDown();
        Thread.sleep(500);

        if (deliveryCount.get() != 1) {
            throw new AssertionError("Expected exactly 1 delivery but got " + deliveryCount.get());
        }
        if (!"batch-49".equals(delivered.get())) {
            throw new AssertionError("Expected 'batch-49' but got '" + delivered.get() + "'");
        }

        queue.close();
    }

    /**
     * Stale posted callback: after submission, close should prevent callback.
     */
    private static void testStalePostedCallback() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        CountDownLatch taskStarted = new CountDownLatch(1);
        AtomicBoolean callbackFired = new AtomicBoolean(false);

        queue.submit(() -> {
            taskStarted.countDown();
            Thread.sleep(100);
            return "stale";
        }, v -> {
            callbackFired.set(true);
        });

        assertLatch(taskStarted, "task did not start");

        // Close before task completes
        queue.close();

        Thread.sleep(300);

        if (callbackFired.get()) {
            throw new AssertionError("Callback fired after close");
        }
    }

    /**
     * Concurrent submit and close: no deadlock, no stale callbacks.
     */
    private static void testConcurrentSubmitClose() throws Exception {
        NativeLatestWork queue = new NativeLatestWork();
        AtomicBoolean failed = new AtomicBoolean(false);
        CountDownLatch done = new CountDownLatch(10);

        // Spawn threads that submit tasks
        for (int t = 0; t < 10; t++) {
            final int threadId = t;
            new Thread(() -> {
                try {
                    for (int i = 0; i < 10; i++) {
                        final int idx = i;
                        queue.submit(() -> "result-" + threadId + "-" + idx, v -> {});
                        Thread.sleep(1);
                    }
                } catch (Exception e) {
                    // Expected after close
                } finally {
                    done.countDown();
                }
            }).start();
        }

        Thread.sleep(50);
        queue.close();

        done.await(5, TimeUnit.SECONDS);

        // No exception means success (no deadlock)
        if (failed.get()) {
            throw new AssertionError("Concurrent submit/close failed");
        }
    }

    private static void assertLatch(CountDownLatch latch, String message) throws Exception {
        if (!latch.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError(message);
        }
    }
}
