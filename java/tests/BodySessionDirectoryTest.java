import capabilities.BodySessionDirectory;
import capabilities.NativeFileChannel;
import capabilities.BodyEpisodeState;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class BodySessionDirectoryTest {
    public static void main(String[] args) {
        try {
            testCreateAndClose();
            testSessionIsolation();
            testBoundedSessions();
            testStaleSession();
            testInvalidSessionId();
            testUniqueIds();
            System.out.println("All tests passed.");
        } catch (Throwable t) {
            System.err.println("Test failed: " + t.getMessage());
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
            BodySessionDirectory dir = new BodySessionDirectory(root, 10, 1_000_000L);
            String id = dir.createSession();
            dir.getSensors(id);
            try { Thread.sleep(2); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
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
}
