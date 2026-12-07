package shared;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Independent helper to read schema-1 JSONL telemetry sessions and
 * produce grouped error summaries.  No raw error messages are exposed.
 * Each call independently scans files, deduplicates sessions, and
 * applies conservative allowlists for all string fields.
 */
public final class UsageErrorSummary {

    private UsageErrorSummary() {}

    /** Single error group: safe fields only. */
    public record ErrorGroup(
        String instrument,
        String operation,
        String type,
        String source,
        int line,
        long count
    ) {}

    // -- allowlists (informed by UsageTelemetry / ErrorDetails) --------------------
    private static final Set<String> JAVA_TYPES = Set.of(
        "IOException","EOFException","FileNotFoundException","NoSuchFileException",
        "FileAlreadyExistsException","AccessDeniedException","IllegalArgumentException",
        "IllegalStateException","NumberFormatException","NullPointerException",
        "IndexOutOfBoundsException","ArrayIndexOutOfBoundsException","ClassCastException",
        "UnsupportedOperationException","ArithmeticException","SecurityException",
        "TimeoutException","InterruptedException","CancellationException",
        "ExecutionException","RejectedExecutionException","OutOfMemoryError",
        "StackOverflowError","AssertionError","ExceptionInInitializerError",
        "NoClassDefFoundError","ClassNotFoundException","LineUnavailableException",
        "UnsupportedAudioFileException","RemoteError","RuntimeException","Exception",
        "HttpTimeoutException","ConnectException","OverlappingFileLockException"
    );

    private static final Set<String> PY_TYPES = Set.of(
        "ValueError","TypeError","KeyError","IndexError","AttributeError",
        "NameError","ImportError","ModuleNotFoundError","FileNotFoundError",
        "FileExistsError","PermissionError","OSError","IOError","RuntimeError",
        "TimeoutError","ConnectionError","EOFError","UnicodeDecodeError",
        "UnicodeEncodeError","JSONDecodeError","OverflowError","ZeroDivisionError",
        "AssertionError","MemoryError","NotImplementedError","PortAudioError",
        "OperationalError","IntegrityError","DatabaseError","ProgrammingError",
        "KeyboardInterrupt","CancelledError","BudgetBlocked","OpenRouterError",
        "SyntaxError","CalledProcessError"
    );

    private static final Set<String> PY_MODULES = Set.of(
        "forbantearny.playground.worker","forbantearny.playground.registry",
        "forbantearny.playground.shell","forbantearny.playground.audio_adapter",
        "forbantearny.playground.signal_adapter","forbantearny.playground.tone_adapter",
        "forbantearny.playground.mic_adapter","forbantearny.playground.corpus_adapter",
        "forbantearny.playground.keflex_adapter","forbantearny.playground.genetics_adapter",
        "forbantearny.playground.randomness_adapter","forbantearny.audio.pcm",
        "forbantearny.audio.effects","forbantearny.audio.devices","forbantearny.audio.tones",
        "forbantearny.audio.analysis","forbantearny.audio.composition",
        "forbantearny.text_repository","forbantearny.config","forbantearny.resources",
        "forbantearny.ipc.channel","forbantearny.language.search",
        "forbantearny.language.corpus","forbantearny.language.nlp",
        "forbantearny.language.words","forbantearny.speech.local","waves.chaos.keflex",
        "waves.chaos.gametes","forbantearny.ant_colony","forbantearny.ant_tools",
        "forbantearny.worker_ants","forbantearny.playground.ant_adapter",
        "forbantearny.llm.openrouter"
    );

    private static final Pattern JAVA_SOURCE_PATTERN =
        Pattern.compile("(?:shared|toys|capabilities)\\.[A-Za-z_$][A-Za-z0-9_$]{0,100}");

    // -- caps --------------------------------------------------------------------
    private static final int MAX_FILES = 100;
    private static final long MAX_TOTAL_BYTES = 100L * 1024 * 1024; // 100 MiB
    private static final int MAX_GROUPS = 1000;
    private static final long MAX_COUNT_PER_GROUP = 1_000_000L;
    private static final long MAX_BYTES_PER_FILE = 2L * 1024 * 1024; // 2 MiB

    /** Read from the standard repository telemetry directory. */
    public static List<ErrorGroup> summarize() throws IOException {
        Path root = RepositoryRoot.find();
        return summarize(root.resolve("telemetry/sessions"));
    }

    /** Read from a specific directory (useful for testing). */
    public static List<ErrorGroup> summarize(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();

        // First pass: collect all valid session IDs from session_start events.
        Set<String> validSessions = new HashSet<>();
        List<Path> files = new ArrayList<>();
        long totalBytes = 0;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, entry -> {
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) return false;
            String name = entry.getFileName().toString();
            return name.endsWith(".jsonl");
        })) {
            for (Path file : stream) {
                if (files.size() >= MAX_FILES) break;
                long size = Files.size(file);
                if (totalBytes + size > MAX_TOTAL_BYTES) break;
                totalBytes += size;
                files.add(file);
            }
        }

        // Collect session IDs from all files first (deterministic order via files list)
        for (Path file : files) {
            try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                long bytesRead = 0;
                String line;
                while ((line = br.readLine()) != null) {
                    bytesRead += line.getBytes(StandardCharsets.UTF_8).length + 1;
                    if (bytesRead > MAX_BYTES_PER_FILE) break;
                    if (line.isBlank()) continue;
                    Object parsed;
                    try {
                        parsed = Json.read(line);
                    } catch (Exception e) {
                        continue; // malformed line, skip
                    }
                    if (!(parsed instanceof Map<?,?> rec)) continue;
                    if (!"session_start".equals(rec.get("event"))) continue;
                    Object schemaObj = rec.get("schema");
                    if (!(schemaObj instanceof Number schemaNum) || schemaNum.intValue() != 1) continue;
                    Object sessionObj = rec.get("session");
                    if (sessionObj instanceof String sessionId && !sessionId.isEmpty()) {
                        validSessions.add(sessionId);
                    }
                }
            } catch (IOException e) {
                // skip unreadable file
            }
        }

        // Second pass: process error events from files, only for valid sessions.
        Map<String, GroupAccum> groups = new LinkedHashMap<>();

        for (Path file : files) {
            try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                long bytesRead = 0;
                String line;
                while ((line = br.readLine()) != null) {
                    bytesRead += line.getBytes(StandardCharsets.UTF_8).length + 1;
                    if (bytesRead > MAX_BYTES_PER_FILE) break;
                    if (line.isBlank()) continue;
                    Object parsed;
                    try {
                        parsed = Json.read(line);
                    } catch (Exception e) {
                        continue; // malformed tail, skip
                    }
                    if (!(parsed instanceof Map<?,?> rec)) continue;
                    if (!"error".equals(rec.get("event"))) continue;

                    // Only process if session is valid
                    Object sessionObj = rec.get("session");
                    if (!(sessionObj instanceof String sessionId) || !validSessions.contains(sessionId)) {
                        continue;
                    }

                    String language = rec.get("language") instanceof String lang ? lang : "java";
                    String rawInstrument = rec.get("instrument") instanceof String s ? s : "";
                    String rawOperation = rec.get("operation") instanceof String s ? s : "";
                    String rawType = rec.get("type") instanceof String s ? s : "";
                    long count = (rec.get("count") instanceof Number n) ? n.longValue() : 1L;
                    if (count <= 0) count = 1L;
                    if (count > MAX_COUNT_PER_GROUP) count = MAX_COUNT_PER_GROUP;

                    // Apply allowlists
                    String instrument = UsageTelemetry.instrumentId(rawInstrument);
                    String operation = UsageTelemetry.operationId(rawOperation);
                    String type = safeType(rawType, language);

                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> frames = rec.get("frames") instanceof List
                        ? (List<Map<String, Object>>) rec.get("frames")
                        : List.of();

                    if (frames.isEmpty()) {
                        addGroup(groups, instrument, operation, type, "other", 0, count);
                    } else {
                        for (Map<String, Object> frame : frames) {
                            String rawSource = frame.get("source") instanceof String s ? s : "";
                            int lineNum = (frame.get("line") instanceof Number n) ? n.intValue() : 0;
                            if (lineNum < 0) lineNum = 0;
                            String source = safeSource(rawSource, language);
                            addGroup(groups, instrument, operation, type, source, lineNum, count);
                        }
                    }

                    // Enforce max groups cap: once exceeded, stop adding new groups
                    if (groups.size() > MAX_GROUPS) {
                        // Remove the last inserted group to keep at MAX_GROUPS?
                        // We'll simply stop adding new groups (do nothing for subsequent errors).
                        // Since we use LinkedHashMap, we can't easily remove last, but we can
                        // check before adding. We'll rely on the addGroup method to check.
                    }
                }
            } catch (IOException e) {
                // skip unreadable file
            }
        }

        // If groups exceed MAX_GROUPS, trim (remove excess entries from the end)
        if (groups.size() > MAX_GROUPS) {
            List<Map.Entry<String, GroupAccum>> entries = new ArrayList<>(groups.entrySet());
            groups.clear();
            for (int i = 0; i < MAX_GROUPS; i++) {
                Map.Entry<String, GroupAccum> e = entries.get(i);
                groups.put(e.getKey(), e.getValue());
            }
        }

        return groups.values().stream()
            .map(a -> new ErrorGroup(a.instrument, a.operation, a.type, a.source, a.line, a.count))
            .toList();
    }

    // -- internal helpers ----------------------------------------------------------

    private static String safeType(String rawType, String language) {
        if (rawType == null || rawType.isEmpty()) return "other-error";
        if ("python".equals(language)) {
            return PY_TYPES.contains(rawType) ? rawType : "other-error";
        } else {
            // default to java
            return JAVA_TYPES.contains(rawType) ? rawType : "other-error";
        }
    }

    private static String safeSource(String rawSource, String language) {
        if (rawSource == null || rawSource.isEmpty()) return "other";
        if ("python".equals(language)) {
            return PY_MODULES.contains(rawSource) ? rawSource : "other";
        } else {
            // java: must match known class name pattern
            return JAVA_SOURCE_PATTERN.matcher(rawSource).matches() ? rawSource : "other";
        }
    }

    private static void addGroup(Map<String, GroupAccum> groups,
                                  String instrument, String operation, String type,
                                  String source, int line, long count) {
        if (groups.size() >= MAX_GROUPS) return; // cap reached
        String key = instrument + "\0" + operation + "\0" + type + "\0" + source + "\0" + line;
        GroupAccum a = groups.get(key);
        if (a == null) {
            a = new GroupAccum(instrument, operation, type, source, line);
            groups.put(key, a);
        }
        a.count += count;
        if (a.count > MAX_COUNT_PER_GROUP) a.count = MAX_COUNT_PER_GROUP;
    }

    private static class GroupAccum {
        final String instrument, operation, type, source;
        final int line;
        long count;
        GroupAccum(String instrument, String operation, String type, String source, int line) {
            this.instrument = instrument;
            this.operation = operation;
            this.type = type;
            this.source = source;
            this.line = line;
        }
    }
}