import shared.UsageErrorSummary;
import shared.UsageErrorSummary.ErrorGroup;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Standalone regression test for UsageErrorSummary. */
public final class UsageErrorSummaryTest {
    public static void main(String[] args) throws Exception {
        // Create a temporary directory with test telemetry files.
        Path tempDir = Files.createTempDirectory("usage-summary-test");
        try {
            // File 1: two error events (one with frames, one without).
            Path f1 = tempDir.resolve("2025-01-01-java-a1b2c3.jsonl");
            Files.writeString(f1,
                "{\"event\":\"session_start\",\"session\":\"a1b2c3\",\"schema\":1}\n" +
                "{\"event\":\"error\",\"instrument\":\"keflex\",\"operation\":\"job\",\"type\":\"IOException\"," +
                "\"frames\":[{\"source\":\"shared.UsageTelemetry\",\"line\":123}],\"count\":2}\n" +
                "{\"event\":\"error\",\"instrument\":\"keflex\",\"operation\":\"background:scan\",\"type\":\"EOFException\"," +
                "\"frames\":[{\"source\":\"shared.UsageTelemetry\",\"line\":200}],\"count\":1}\n" +
                "{\"event\":\"error\",\"instrument\":\"corpus\",\"operation\":\"ingest\",\"type\":\"FileNotFoundException\"," +
                "\"count\":3}\n",
                StandardCharsets.UTF_8);

            // File 2: another error overlapping with first.
            Path f2 = tempDir.resolve("2025-01-02-java-d4e5f6.jsonl");
            Files.writeString(f2,
                "{\"event\":\"session_start\",\"session\":\"d4e5f6\"}\n" +
                "{\"event\":\"error\",\"instrument\":\"keflex\",\"operation\":\"job\",\"type\":\"IOException\"," +
                "\"frames\":[{\"source\":\"shared.UsageTelemetry\",\"line\":123}],\"count\":1}\n" +
                "incomplete line\n",
                StandardCharsets.UTF_8);

            // File 3: malformed line, should be skipped.
            Path f3 = tempDir.resolve("2025-01-03-java-x9y8z7.jsonl");
            Files.writeString(f3,
                "not json\n" +
                "{\"event\":\"error\",\"instrument\":\"keflex\",\"operation\":\"job\",\"type\":\"IOException\"," +
                "\"frames\":[{\"source\":\"shared.UsageTelemetry\",\"line\":123}],\"count\":5}\n",
                StandardCharsets.UTF_8);

            // Run summary on the temp directory.
            List<ErrorGroup> groups = UsageErrorSummary.summarize(tempDir);

            // Verify results.
            // Expected groups (order may vary but we check totals):
            // - (keflex, job, IOException, shared.UsageTelemetry, 123) count = 2+1+5 = 8
            // - (keflex, background:scan, EOFException, shared.UsageTelemetry, 200) count = 1
            // - (corpus, ingest, FileNotFoundException, "", 0) count = 3

            Map<String, Long> actual = new LinkedHashMap<>();
            for (ErrorGroup g : groups) {
                String key = g.instrument() + "|" + g.operation() + "|" + g.type() + "|" + g.source() + "|" + g.line();
                actual.put(key, actual.getOrDefault(key, 0L) + g.count());
            }

            boolean ok = true;
            ok &= check(actual, "keflex|job|IOException|shared.UsageTelemetry|123", 8L);
            ok &= check(actual, "keflex|background:scan|EOFException|shared.UsageTelemetry|200", 1L);
            ok &= check(actual, "corpus|ingest|FileNotFoundException||0", 3L);
            ok &= actual.size() == 3; // no extra groups

            if (ok) {
                System.out.println("PASS");
            } else {
                System.err.println("FAIL: unexpected summary");
                for (var e : actual.entrySet()) {
                    System.err.println("  " + e.getKey() + " -> " + e.getValue());
                }
                throw new AssertionError("UsageErrorSummary test failed");
            }
        } finally {
            // Clean up temp directory
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(tempDir)) {
                for (Path p : ds) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    private static boolean check(Map<String, Long> actual, String key, long expected) {
        Long v = actual.get(key);
        if (v == null) {
            System.err.println("Missing group: " + key);
            return false;
        }
        if (v != expected) {
            System.err.println("Group " + key + " expected " + expected + " but got " + v);
            return false;
        }
        return true;
    }
}
