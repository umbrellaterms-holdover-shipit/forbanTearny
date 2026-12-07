package capabilities;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class NativeCorpusSession implements AutoCloseable {
    public final NativeCorpus repository = new NativeCorpus();
    private final AtomicBoolean cancel = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Map<String, Object> progress = Map.of("running", false);
    private volatile Thread thread;

    public Map<String, Object> progress() {
        return progress;
    }

    public synchronized Map<String, Object> start(String root) {
        return begin(root, false);
    }

    public synchronized Map<String, Object> optimize() {
        return begin(null, true);
    }

    private Map<String, Object> begin(String root, boolean optimize) {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Scan already running");
        }
        cancel.set(false);
        Map<String, Object> initial = Map.of(
            "running", true,
            "mode", optimize ? "optimize" : "scan",
            "found", 0,
            "indexed", 0,
            "unchanged", 0,
            "skipped", 0,
            "errors", 0
        );
        progress = sanitize(initial);
        AtomicReference<Map<String, Object>> lastProgress = new AtomicReference<>(progress);
        Consumer<Map<String, Object>> progressUpdater = m -> {
            Map<String, Object> sanitized = sanitize(m);
            lastProgress.set(sanitized);
            progress = sanitized;
        };
        thread = new Thread(() -> {
            try {
                if (cancel.get()) {
                    throw new CancellationException();
                }
                if (optimize) {
                    repository.optimize(progressUpdater, cancel::get);
                } else {
                    repository.scan(Path.of(root), progressUpdater, cancel::get);
                }
                // Normal completion – repository should have set running=false,
                // but ensure outcome is present.
                Map<String, Object> current = lastProgress.get();
                Map<String, Object> finalProgress = new HashMap<>(current);
                finalProgress.put("running", false);
                finalProgress.putIfAbsent("outcome", "completed");
                progress = sanitize(Collections.unmodifiableMap(finalProgress));
            } catch (CancellationException e) {
                Map<String, Object> current = lastProgress.get();
                Map<String, Object> cancelled = new HashMap<>(current);
                cancelled.put("running", false);
                cancelled.put("outcome", "cancelled");
                progress = sanitize(Collections.unmodifiableMap(cancelled));
            } catch (Exception e) {
                Map<String, Object> current = lastProgress.get();
                Map<String, Object> failed = new HashMap<>(current);
                failed.put("running", false);
                failed.put("outcome", "failed");
                failed.put("last_error", String.valueOf(e.getMessage()));
                progress = sanitize(Collections.unmodifiableMap(failed));
            } finally {
                running.set(false);
                thread = null;
            }
        }, "native-corpus-scan");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        return progress;
    }

    public void stop() {
        cancel.set(true);
    }

    public void close() {
        stop();
        // Non-blocking – do not wait for thread.
    }

    /**
     * Remove any keys that could leak raw file paths from the progress map.
     * Keys containing "path" or "file" are stripped.
     */
    private static Map<String, Object> sanitize(Map<String, Object> raw) {
        boolean needsFilter = raw.keySet().stream().anyMatch(k -> k.contains("path") || k.contains("file"));
        if (!needsFilter) {
            return raw;
        }
        Map<String, Object> clean = new HashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            String key = e.getKey();
            if (!key.contains("path") && !key.contains("file")) {
                clean.put(key, e.getValue());
            }
        }
        return Collections.unmodifiableMap(clean);
    }
}