package capabilities;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class BodySessionDirectory {
    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("[a-f0-9]{32}");
    private static final int DEFAULT_MAX_SESSIONS = 64;
    private static final long DEFAULT_EXPIRY_NANOS = 600_000_000_000L;

    private final Path root;
    private final int maxSessions;
    private final long expiryNanos;
    private final Map<String, SessionEntry> sessions = new ConcurrentHashMap<>();

    public BodySessionDirectory(Path root) {
        this(root, DEFAULT_MAX_SESSIONS, DEFAULT_EXPIRY_NANOS);
    }

    public BodySessionDirectory(Path root, int maxSessions, long expiryNanos) {
        this.root = root.toAbsolutePath().normalize();
        this.maxSessions = maxSessions;
        this.expiryNanos = expiryNanos;
    }

    public String createSession() throws IOException {
        if (sessions.size() >= maxSessions) {
            throw new IOException("Maximum active sessions reached: " + maxSessions);
        }
        String id;
        do {
            id = UUID.randomUUID().toString().replace("-", "");
        } while (sessions.containsKey(id) || Files.exists(sessionDir(id)));

        Path sessionRoot = sessionDir(id);
        Files.createDirectories(sessionRoot);
        NativeFileChannel sensors = new NativeFileChannel(sessionRoot, "sensors", 4, 4096);
        NativeFileChannel motors = new NativeFileChannel(sessionRoot, "motors", 4, 4096);
        BodyEpisodeState episodeState = new BodyEpisodeState();
        SessionEntry entry = new SessionEntry(id, sensors, motors, episodeState, System.nanoTime());
        sessions.put(id, entry);
        return id;
    }

    public void closeSession(String id) throws IOException {
        SessionEntry entry = sessions.remove(id);
        if (entry == null) {
            throw new IllegalArgumentException("Session not found: " + id);
        }
        Path sessionRoot = sessionDir(id);
        if (Files.isDirectory(sessionRoot)) {
            try (var paths = Files.walk(sessionRoot)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
        }
    }

    public NativeFileChannel getSensors(String id) throws IOException {
        return getEntry(id).sensors;
    }

    public NativeFileChannel getMotors(String id) throws IOException {
        return getEntry(id).motors;
    }

    public BodyEpisodeState getEpisodeState(String id) throws IOException {
        return getEntry(id).episodeState;
    }

    public int activeCount() {
        return sessions.size();
    }

    public void expireStale() {
        long now = System.nanoTime();
        sessions.entrySet().removeIf(e -> now - e.getValue().lastAccess > expiryNanos);
    }

    private SessionEntry getEntry(String id) throws IOException {
        validateId(id);
        SessionEntry entry = sessions.get(id);
        if (entry == null) {
            throw new IllegalArgumentException("Session not found: " + id);
        }
        long now = System.nanoTime();
        if (now - entry.lastAccess > expiryNanos) {
            sessions.remove(id);
            throw new IOException("Session expired: " + id);
        }
        entry.lastAccess = now;
        return entry;
    }

    private void validateId(String id) throws IOException {
        if (id == null || !SESSION_ID_PATTERN.matcher(id).matches()) {
            throw new IOException("Invalid session identifier");
        }
        if (id.contains("..") || id.contains("/") || id.contains("\\")) {
            throw new IOException("Invalid session identifier");
        }
    }

    private Path sessionDir(String id) {
        return root.resolve("sessions").resolve(id);
    }

    private static final class SessionEntry {
        final String id;
        final NativeFileChannel sensors;
        final NativeFileChannel motors;
        final BodyEpisodeState episodeState;
        volatile long lastAccess;

        SessionEntry(String id, NativeFileChannel sensors, NativeFileChannel motors,
                     BodyEpisodeState episodeState, long lastAccess) {
            this.id = id;
            this.sensors = sensors;
            this.motors = motors;
            this.episodeState = episodeState;
            this.lastAccess = lastAccess;
        }
    }
}
