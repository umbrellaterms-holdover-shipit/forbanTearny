package capabilities;

import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * A bounded, cancellable, latest-request-wins background queue for text UI consumers.
 * One worker thread per instance. Each request replaces any pending request and cancels any running work.
 * Completion is delivered via a supplied dispatcher only if the request is still current.
 * Close cancels pending and running work and shuts down the worker; never blocks the calling thread.
 */
public class NativeLatestWork implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "native-latest-work");
        t.setDaemon(true);
        return t;
    });
    private volatile long version = 0;
    private volatile Future<?> runningFuture;
    private volatile boolean closed = false;

    /**
     * Submit a cancellable task. If a task is already pending or running, it is cancelled.
     * The result is delivered via {@code dispatcher} only if this submission is still the latest.
     * @param <T> result type
     * @param task work to execute
     * @param dispatcher consumer for the result (called on worker thread, must dispatch to EDT if needed)
     * @param errorHandler consumer for exceptions (called on worker thread, may be null)
     */
    public <T> void submit(Callable<T> task, Consumer<T> dispatcher, Consumer<Throwable> errorHandler) {
        if (closed) return;
        long myVersion = ++version;
        // Cancel any pending or running work
        Future<?> f = runningFuture;
        if (f != null && !f.isDone()) {
            f.cancel(true);
        }
        // Submit new work
        runningFuture = worker.submit(() -> {
            if (closed || myVersion != version) {
                return;
            }
            try {
                T result = task.call();
                if (!closed && myVersion == version) {
                    dispatcher.accept(result);
                }
            } catch (Exception e) {
                if (!closed && myVersion == version && errorHandler != null) {
                    errorHandler.accept(e);
                }
            }
        });
    }

    /**
     * Submit without error handler.
     */
    public <T> void submit(Callable<T> task, Consumer<T> dispatcher) {
        submit(task, dispatcher, null);
    }

    /**
     * Returns the current version number (incremented on each submit).
     */
    public long currentVersion() {
        return version;
    }

    /**
     * Cancel any pending or running work and shut down the worker thread.
     * This method does not block waiting for the worker to terminate.
     */
    @Override
    public void close() {
        closed = true;
        version++; // invalidate any pending submissions
        Future<?> f = runningFuture;
        if (f != null) {
            f.cancel(true);
        }
        worker.shutdownNow();
    }
}
