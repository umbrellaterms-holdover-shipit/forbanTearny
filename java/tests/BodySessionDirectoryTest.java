import capabilities.BodySessionDirectory;
import capabilities.NativeFileChannel;
import capabilities.BodyEpisodeState;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public final class BodySessionDirectoryTest {
    public static void main(String[] args) {
        try {
            testCreateAndClose();
            testSessionIsolation();
            testBoundedSessions();
            testStaleSession();
            testInvalidSessionId();
            testUniqueIds();
            testConcurrentCapacity();
            testExpiryCleanup();
            testInvalidLimits();
            testPayloadWriteReadAck();
            testSafeOwnership();
            System.out.println("All tests passed.");
        } catch (Throwable t) {
            System.err.println("Test failed: " + t.getMessage());
            t.printStackTrace();
            throw new AssertionError(t);
        }
    }

    static Path tempDir() throws IOException {
        return Files.createTempDirectory("bsd-test-");
    }

    static void cleanup(Path dir) {
        try {
            if (Files.isDirectory(dir)) {
                try (var paths = Files.walk(dir)) {
                    paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
                }
            }
        } catch (IOException ignored) {}
    }

    static void testCreateAndClose() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            String id = dir.createSession();
            if (id == null || id.length() != 32) throw new AssertionError("Invalid session ID");
            if (dir.activeCount() != 1) throw new AssertionError("Active count should be 1");
            NativeFileChannel sensors = dir.getSensors(id);
            NativeFileChannel motors = dir.getMotors(id);
            if (sensors == null || motors == null) throw new AssertionError("Null queues");
            BodyEpisodeState state = dir.getEpisodeState(id);
            if (!state.active()) throw new AssertionError("State should be active");
            dir.closeSession(id);
            if (dir.activeCount() != 0) throw new AssertionError("Active count should be 0 after close");
            Path sessionDir = root.resolve("sessions").resolve(id);
            if (Files.exists(sessionDir)) throw new AssertionError("Session directory should be deleted");
        } finally {
            cleanup(root);
        }
    }

    static void testSessionIsolation() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            String id1 = dir.createSession();
            String id2 = dir.createSession();
            NativeFileChannel s1 = dir.getSensors(id1);
            byte[] data = {1, 2, 3};
            s1.write(data);
            NativeFileChannel s2 = dir.getSensors(id2);
            try {
                s2.read();
                throw new AssertionError("Should be empty");
            } catch (IOException e) {
                if (!"FileChannel empty".equals(e.getMessage())) throw e;
            }
            dir.closeSession(id1);
            dir.closeSession(id2);
        } finally {
            cleanup(root);
        }
    }

    static void testBoundedSessions() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root, 3, 600_000_000_000L);
            String id1 = dir.createSession();
            String id2 = dir.createSession();
            String id3 = dir.createSession();
            try {
                dir.createSession();
                throw new AssertionError("Should have thrown when exceeding max");
            } catch (IOException e) { /* expected */ }
            dir.closeSession(id1);
            String id4 = dir.createSession();
            if (id4 == null) throw new AssertionError("Should create after close");
            dir.closeSession(id2);
            dir.closeSession(id3);
            dir.closeSession(id4);
        } finally {
            cleanup(root);
        }
    }

    static void testStaleSession() throws IOException {
        Path root = tempDir();
        try {
            AtomicLong fakeClock = new AtomicLong(0);
            BodySessionDirectory dir = new BodySessionDirectory(root, 10, 100, fakeClock::get);
            String id = dir.createSession();
            dir.getSensors(id);
            fakeClock.set(200);
            try {
                dir.getSensors(id);
                throw new AssertionError("Should have thrown expired");
            } catch (IOException e) {
                if (!e.getMessage().contains("expired")) throw e;
            }
            if (dir.activeCount() != 0) throw new AssertionError("Stale session should be removed");
        } finally {
            cleanup(root);
        }
    }

    static void testInvalidSessionId() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            try {
                dir.getSensors(null);
                throw new AssertionError("Should throw for null");
            } catch (IOException e) { /* expected */ }
            try {
                dir.getSensors("short");
                throw new AssertionError("Should throw for short");
            } catch (IOException e) { /* expected */ }
            try {
                dir.getSensors("../../../etc/passwd");
                throw new AssertionError("Should throw for traversal");
            } catch (IOException e) { /* expected */ }
        } finally {
            cleanup(root);
        }
    }

    static void testUniqueIds() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < 10; i++) {
                String id = dir.createSession();
                if (!ids.add(id)) throw new AssertionError("Duplicate ID");
            }
            for (String id : ids) dir.closeSession(id);
        } finally {
            cleanup(root);
        }
    }

    static void testConcurrentCapacity() throws Exception {
        Path root = tempDir();
        try {
            int maxSessions = 4;
            BodySessionDirectory dir = new BodySessionDirectory(root, maxSessions, 600_000_000_000L);
            int threadCount = 8;
            ExecutorService exec = Executors.newFixedThreadPool(threadCount);
            AtomicLong successCount = new AtomicLong(0);
            AtomicLong failureCount = new AtomicLong(0);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                futures.add(exec.submit(() -> {
                    try {
                        String id = dir.createSession();
                        successCount.incrementAndGet();
                        return id;
                    } catch (IOException e) {
                        failureCount.incrementAndGet();
                        return null;
                    }
                }));
            }
            for (Future<?> f : futures) f.get(5, TimeUnit.SECONDS);
            exec.shutdown();
            int totalCreated = (int) successCount.get();
            if (totalCreated > maxSessions) throw new AssertionError("Created " + totalCreated + " sessions but max is " + maxSessions);
            if (failureCount.get() == 0) throw new AssertionError("Expected some failures with " + threadCount + " threads on " + maxSessions + " slots");
            if (dir.activeCount() != totalCreated) throw new AssertionError("Active count mismatch: " + dir.activeCount() + " vs " + totalCreated);
            for (String id : dir.listSessions()) dir.closeSession(id);
        } finally {
            cleanup(root);
        }
    }

    static void testExpiryCleanup() throws IOException {
        Path root = tempDir();
        try {
            AtomicLong fakeClock = new AtomicLong(0);
            BodySessionDirectory dir = new BodySessionDirectory(root, 10, 100, fakeClock::get);
            String id = dir.createSession();
            fakeClock.set(50);
            dir.getSensors(id);
            fakeClock.set(200);
            dir.expireStale();
            if (dir.activeCount() != 0) throw new AssertionError("Expired session should be removed after expireStale");
            Path sessionDir = root.resolve("sessions").resolve(id);
            if (Files.exists(sessionDir)) throw new AssertionError("Session directory should remain until closeSession");
        } finally {
            cleanup(root);
        }
    }

    static void testInvalidLimits() throws IOException {
        Path root = tempDir();
        try {
            try {
                new BodySessionDirectory(root, 0, 600_000_000_000L);
                throw new AssertionError("Should throw for maxSessions=0");
            } catch (IllegalArgumentException e) { /* expected */ }
            try {
                new BodySessionDirectory(root, -1, 600_000_000_000L);
                throw new AssertionError("Should throw for negative maxSessions");
            } catch (IllegalArgumentException e) { /* expected */ }
            try {
                new BodySessionDirectory(root, 10, -1);
                throw new AssertionError("Should throw for negative expiry");
            } catch (IllegalArgumentException e) { /* expected */ }
        } finally {
            cleanup(root);
        }
    }

    static void testPayloadWriteReadAck() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            String id = dir.createSession();
            NativeFileChannel sensors = dir.getSensors(id);
            byte[] payload = {10, 20, 30, 40, 50};
            sensors.write(payload);
            NativeFileChannel.Block block = sensors.read();
            byte[] received = block.data();
            if (!Arrays.equals(payload, received)) throw new AssertionError("Payload mismatch");
            block.ack();
            try {
                sensors.read();
                throw new AssertionError("Should be empty after ack");
            } catch (IOException e) {
                if (!"FileChannel empty".equals(e.getMessage())) throw e;
            }
            dir.closeSession(id);
        } finally {
            cleanup(root);
        }
    }

    static void testSafeOwnership() throws IOException {
        Path root = tempDir();
        try {
            BodySessionDirectory dir = new BodySessionDirectory(root);
            String id = dir.createSession();
            try {
                dir.getSensors("nonexistent");
                throw new AssertionError("Should throw for nonexistent");
            } catch (IllegalArgumentException e) { /* expected */ }
            try {
                dir.closeSession("nonexistent");
                throw new AssertionError("Should throw for nonexistent close");
            } catch (IllegalArgumentException e) { /* expected */ }
            dir.closeSession(id);
            try {
                dir.getSensors(id);
                throw new AssertionError("Should throw for closed session");
            } catch (IllegalArgumentException e) { /* expected */ }
        } finally {
            cleanup(root);
        }
    }
}
