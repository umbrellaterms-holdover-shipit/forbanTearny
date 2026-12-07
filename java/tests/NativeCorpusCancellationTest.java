import capabilities.NativeCorpus;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class NativeCorpusCancellationTest {
    static void check(boolean b, String label) {
        if (!b) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("native-corpus-cancel-test");
        try {
            Path root = Files.createDirectory(temp.resolve("texts"));
            Path db = temp.resolve("index");
            int fileCount = 20;
            for (int i = 0; i < fileCount; i++) {
                Files.writeString(root.resolve("file" + i + ".txt"),
                    "File " + i + " content with unique words. " +
                    "This is a test file for cancellation. ".repeat(100));
            }

            testCancelScan(root, db);
            testReopenWorks(db);
            testCancelSearch(db);

            System.out.println("All cancellation tests passed.");
        } finally {
            deleteTree(temp);
        }
    }

    static void testCancelScan(Path root, Path db) throws Exception {
        var repo = new NativeCorpus(db);
        AtomicBoolean cancel = new AtomicBoolean(false);
        CountDownLatch processingStarted = new CountDownLatch(1);
        CountDownLatch scanDone = new CountDownLatch(1);

        Thread scanner = new Thread(() -> {
            try {
                repo.scan(root, m -> {
                    // Signal that at least one file is being processed
                    if (m.getOrDefault("current", "").toString().endsWith(".txt")) {
                        processingStarted.countDown();
                    }
                }, cancel::get);
            } catch (Exception e) {
                // expected CancellationException
            } finally {
                scanDone.countDown();
            }
        }, "scanner");
        scanner.start();

        // Wait for scan to start processing a file
        check(processingStarted.await(5, TimeUnit.SECONDS), "scan should start processing files");
        // Cancel immediately
        cancel.set(true);
        // Wait for scan to finish
        check(scanDone.await(10, TimeUnit.SECONDS), "scan should finish after cancellation");

        // Verify no partially published sources: stats should be consistent
        var stats = repo.stats();
        int files = ((Number) stats.get("files")).intValue();
        long passages = ((Number) stats.get("passages")).longValue();
        long bytes = ((Number) stats.get("source_bytes")).longValue();
        // If any files were indexed, they must be complete
        if (files > 0) {
            check(passages > 0, "indexed files must have passages");
            check(bytes > 0, "indexed files must have bytes");
        }
        System.out.println("Files indexed before cancellation: " + files);
    }

    static void testReopenWorks(Path db) throws Exception {
        var reopened = new NativeCorpus(db);
        var results = reopened.search("unique", 10);
        // Should not throw; results may be empty if nothing was indexed
        System.out.println("Reopened search returned " + results.size() + " results");
        // Verify we can still scan new content
        Path extra = db.getParent().resolve("extra.txt");
        Files.writeString(extra, "Extra content for reopening test.");
        reopened.scan(extra, m -> {}, () -> false);
        var after = reopened.search("Extra", 10);
        check(after.size() >= 1, "reopened corpus should accept new content");
    }

    static void testCancelSearch(Path db) throws Exception {
        var repo = new NativeCorpus(db);
        AtomicBoolean cancel = new AtomicBoolean(false);
        CountDownLatch searchStarted = new CountDownLatch(1);

        Thread searcher = new Thread(() -> {
            try {
                searchStarted.countDown();
                repo.search("unique", 10, cancel::get);
            } catch (Exception e) {
                // expected CancellationException
            }
        }, "searcher");
        searcher.start();

        check(searchStarted.await(5, TimeUnit.SECONDS), "search should start");
        cancel.set(true);
        searcher.join(5000);
        check(!searcher.isAlive(), "search should terminate after cancellation");
    }

    static void deleteTree(Path path) throws Exception {
        if (Files.exists(path))
            Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                    Files.delete(f); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                    Files.delete(d); return FileVisitResult.CONTINUE;
                }
            });
    }
}
