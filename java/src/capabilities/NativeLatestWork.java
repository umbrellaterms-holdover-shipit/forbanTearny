package capabilities;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * A bounded, cancellable, latest-request-wins background queue for text UI consumers.
 * One worker thread per instance. At most one pending request (queued).
 * Each request replaces any pending request and cancels any running work.
 * Completion is delivered via a supplied dispatcher only if the request is still current.
 * Close cancels pending and running work and shuts down the worker; never blocks the calling thread.
 */
public class NativeLatestWork implements AutoCloseable {
    private final ThreadPoolExecutor worker;
    private final AtomicLong version = new AtomicLong(0);
    private volatile FutureTask<?> runningTask;
    private volatile boolean closed = false;
    private final ReentrantLock lock = new ReentrantLock();

    public NativeLatestWork() {
        this.worker = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<Runnable>(1),
                r -> {
                    Thread t = new Thread(r, "native-latest-work");
                    t.setDaemon(true);
                    return t;
                });
    }

    /**
     * Submit a cancellable task. If a task is already pending or running, it is cancelled.
     * The result is delivered via {@code dispatcher} only if this submission is still the latest.
     * @param <T> result type
     * @param task work to execute
     * @param dispatcher consumer for the result (called on worker thread, must dispatch to EDT if needed)
     * @param errorHandler consumer for exceptions (called on worker thread, may be null)
     */
    public <T> void submit(Callable<T> task, Consumer<T> dispatcher, Consumer<Throwable> errorHandler) {
        lock.lock();
        try {
            if (closed) return;
            long myVersion = version.incrementAndGet();
            // Cancel any pending or running work
            FutureTask<?> f = runningTask;
            if (f != null && !f.isDone()) {
                f.cancel(true);
                // Remove from queue if still pending
                worker.remove(f);
            }
            // Submit new work using a FutureTask to ensure bounded queue
            FutureTask<Void> ft = new FutureTask<>((Runnable) () -> {
                if (closed || myVersion != version.get()) {
                    return;
                }
                try {
                    T result = task.call();
                    if (!closed && myVersion == version.get()) {
                        dispatcher.accept(result);
                    }
                } catch (Exception e) {
                    if (!closed && myVersion == version.get() && errorHandler != null) {
                        errorHandler.accept(e);
                    }
                }
            }, (Void) null);
            runningTask = ft;
            worker.execute(ft);
        } finally {
            lock.unlock();
        }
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
        return version.get();
    }

    /**
     * Cancel any pending or running work and shut down the worker thread.
     * This method does not block waiting for the worker to terminate.
     */
    @Override
    public void close() {
        lock.lock();
        try {
            closed = true;
            version.incrementAndGet(); // invalidate any pending submissions
            FutureTask<?> f = runningTask;
            if (f != null) {
                f.cancel(true);
                worker.remove(f);
            }
        } finally {
            lock.unlock();
        }
        worker.shutdownNow();
    }

    /**
     * Dispatcher-aware submit: the dispatcher checks version before accepting.
     * The dispatcher receives (result, versionAtSubmit) and should call
     * checkVersion(versionAtSubmit) before applying the result.
     */
    public <T> void submit(Callable<T> task, BiConsumer<T, Long> dispatcher, Consumer<Throwable> errorHandler) {
        lock.lock();
        try {
            if (closed) return;
            long myVersion = version.incrementAndGet();
            FutureTask<?> f = runningTask;
            if (f != null && !f.isDone()) {
                f.cancel(true);
                worker.remove(f);
            }
            final long capturedVersion = myVersion;
            FutureTask<Void> ft = new FutureTask<>((Runnable) () -> {
                if (closed || capturedVersion != version.get()) {
                    return;
                }
                try {
                    T result = task.call();
                    if (!closed && capturedVersion == version.get()) {
                        dispatcher.accept(result, capturedVersion);
                    }
                } catch (Exception e) {
                    if (!closed && capturedVersion == version.get() && errorHandler != null) {
                        errorHandler.accept(e);
                    }
                }
            }, (Void) null);
            runningTask = ft;
            worker.execute(ft);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Check whether a version is still current. Useful for dispatcher callbacks.
     */
    public boolean checkVersion(long expectedVersion) {
        return !closed && expectedVersion == version.get();
    }
}
