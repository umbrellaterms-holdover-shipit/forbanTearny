package shared;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Independent helper to read schema-1 JSONL telemetry sessions and
 * produce grouped error summaries.  No raw error messages are exposed.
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

    private static final Set<Path> processedFiles = new HashSet<>();
    private static final long MAX_BYTES_PER_FILE = 2L * 1024 * 1024;

    /** Read from the standard repository telemetry directory. */
    public static List<ErrorGroup> summarize() throws IOException {
        Path root = RepositoryRoot.find();
        return summarize(root.resolve("telemetry/sessions"));
    }

    /** Read from a specific directory (useful for testing). */
    public static List<ErrorGroup> summarize(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();

        Map<String, GroupAccum> groups = new LinkedHashMap<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.jsonl")) {
            for (Path file : stream) {
                if (!processedFiles.add(file)) continue; // already seen
                processFile(file, groups);
            }
        }

        return groups.values().stream()
            .map(a -> new ErrorGroup(a.instrument, a.operation, a.type, a.source, a.line, a.count))
            .collect(Collectors.toList());
    }

    // -- internal ------------------------------------------------------------------

    private static void processFile(Path file, Map<String, GroupAccum> groups) throws IOException {
        try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            long bytes = 0;
            String line;
            while ((line = br.readLine()) != null) {
                bytes += line.getBytes(StandardCharsets.UTF_8).length + 1; // +1 for newline
                if (bytes > MAX_BYTES_PER_FILE) break;
                if (line.isBlank()) continue;
                Map<String, Object> record;
                try {
                    record = parseJson(line);
                } catch (Exception ignored) {
                    continue; // malformed or incomplete tail
                }
                if (!"error".equals(record.get("event"))) continue;

                String instrument = asString(record.get("instrument"));
                String operation = asString(record.get("operation"));
                String type = asString(record.get("type"));
                long count = (record.get("count") instanceof Number n) ? n.longValue() : 1L;

                @SuppressWarnings("unchecked")
                List<Map<String, Object>> frames = record.get("frames") instanceof List
                    ? (List<Map<String, Object>>) record.get("frames")
                    : List.of();

                if (frames.isEmpty()) {
                    addGroup(groups, instrument, operation, type, "", 0, count);
                } else {
                    for (Map<String, Object> frame : frames) {
                        String src = asString(frame.get("source"));
                        int ln = (frame.get("line") instanceof Number n) ? n.intValue() : 0;
                        addGroup(groups, instrument, operation, type, src, ln, count);
                    }
                }
            }
        }
    }

    private static void addGroup(Map<String, GroupAccum> groups,
                                  String instrument, String operation, String type,
                                  String source, int line, long count) {
        String key = instrument + "\0" + operation + "\0" + type + "\0" + source + "\0" + line;
        GroupAccum a = groups.get(key);
        if (a == null) {
            a = new GroupAccum(instrument, operation, type, source, line);
            groups.put(key, a);
        }
        a.count += count;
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

    // -- trivial JSON parser for the subset used by error records ------------------

    private static Map<String, Object> parseJson(String text) {
        return new JsonReader(text).readObject();
    }

    private static String asString(Object v) {
        return v instanceof String s ? s : "";
    }

    private static class JsonReader {
        private final String src;
        private int pos;

        JsonReader(String src) { this.src = src; this.pos = 0; }

        Map<String, Object> readObject() {
            skip();
            if (pos < src.length() && src.charAt(pos) == '{') pos++;
            else throw new RuntimeException("Expected '{'");
            Map<String, Object> map = new LinkedHashMap<>();
            while (true) {
                skip();
                if (pos >= src.length()) throw new RuntimeException("Unexpected EOF");
                if (src.charAt(pos) == '}') { pos++; return map; }
                if (!map.isEmpty()) {
                    if (src.charAt(pos) == ',') pos++;
                    else throw new RuntimeException("Expected ','");
                    skip();
                }
                String key = readString();
                skip();
                if (pos < src.length() && src.charAt(pos) == ':') pos++;
                else throw new RuntimeException("Expected ':'");
                skip();
                Object value = readValue();
                map.put(key, value);
            }
        }

        private Object readValue() {
            skip();
            if (pos >= src.length()) throw new RuntimeException("Unexpected EOF");
            char c = src.charAt(pos);
            if (c == '"') return readString();
            if (c == '{') return readObject();
            if (c == '[') return readArray();
            if (c == 't' || c == 'f' || c == 'n') return readLiteral();
            return readNumber();
        }

        private String readString() {
            skip();
            if (pos >= src.length() || src.charAt(pos) != '"') throw new RuntimeException("Expected '\"'");
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == '"') { pos++; return sb.toString(); }
                if (c == '\\') {
                    pos++;
                    if (pos >= src.length()) throw new RuntimeException("Unexpected EOF after backslash");
                    char esc = src.charAt(pos);
                    switch (esc) {
                        case '"': case '\\': case '/': sb.append(esc); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 < src.length()) {
                                String hex = src.substring(pos+1, pos+5);
                                sb.append((char) Integer.parseInt(hex, 16));
                                pos += 4;
                            } else throw new RuntimeException("Bad unicode escape");
                            break;
                        default: throw new RuntimeException("Unknown escape: " + esc);
                    }
                    pos++;
                } else {
                    sb.append(c);
                    pos++;
                }
            }
            throw new RuntimeException("Unterminated string");
        }

        private List<Object> readArray() {
            skip();
            if (pos < src.length() && src.charAt(pos) == '[') pos++;
            else throw new RuntimeException("Expected '['");
            List<Object> list = new ArrayList<>();
            while (true) {
                skip();
                if (pos >= src.length()) throw new RuntimeException("Unexpected EOF");
                if (src.charAt(pos) == ']') { pos++; return list; }
                if (!list.isEmpty()) {
                    if (src.charAt(pos) == ',') pos++;
                    else throw new RuntimeException("Expected ','");
                    skip();
                }
                list.add(readValue());
            }
        }

        private Object readLiteral() {
            if (src.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (src.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (src.startsWith("null", pos)) { pos += 4; return null; }
            throw new RuntimeException("Unknown literal");
        }

        private Number readNumber() {
            int start = pos;
            if (pos < src.length() && src.charAt(pos) == '-') pos++;
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            String num = src.substring(start, pos);
            if (num.contains(".") || num.contains("e") || num.contains("E"))
                return Double.parseDouble(num);
            long v = Long.parseLong(num);
            if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) return (int) v;
            return v;
        }

        private void skip() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
        }
    }
}
