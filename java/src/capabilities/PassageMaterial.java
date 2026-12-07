package capabilities;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Bounded immutable provenance-bearing passage value with exact original text
 * and derived byte material. UTF-8 material conversion bounded at complete
 * code points (max 8192 bytes). Defensive: null/empty checks on construction.
 */
public final class PassageMaterial {
    private final String originalText;
    private final String source;
    private final String revisionDigest;
    private final String stableId;
    private final byte[] materialBytes;

    private PassageMaterial(String originalText, String source, String revisionDigest) {
        if (originalText == null) throw new IllegalArgumentException("originalText must not be null");
        this.originalText = originalText;
        this.source = source;
        this.revisionDigest = revisionDigest;
        this.materialBytes = toUtf8Bounded(originalText);
        this.stableId = computeStableId(originalText, source);
    }

    public static PassageMaterial of(String originalText) {
        return new PassageMaterial(originalText, null, null);
    }

    public static PassageMaterial of(String originalText, String source) {
        return new PassageMaterial(originalText, source, null);
    }

    public static PassageMaterial of(String originalText, String source, String revisionDigest) {
        return new PassageMaterial(originalText, source, revisionDigest);
    }

    public String originalText() { return originalText; }
    public String source() { return source; }
    public String revisionDigest() { return revisionDigest; }
    public String stableId() { return stableId; }
    public byte[] materialBytes() { return materialBytes.clone(); }

    /** Converts text to UTF-8 bytes bounded at 8192 complete code points. */
    static byte[] toUtf8Bounded(String text) {
        if (text == null) return new byte[0];
        byte[] full = text.getBytes(StandardCharsets.UTF_8);
        if (full.length <= 8192) return full;
        // Truncate at complete code points
        int at = 0, bytes = 0;
        while (at < text.length()) {
            int cp = text.codePointAt(at);
            int len = cp <= 0x7F ? 1 : cp <= 0x7FF ? 2 : cp <= 0xFFFF ? 3 : 4;
            if (bytes + len > 8192) break;
            bytes += len;
            at += Character.charCount(cp);
        }
        return text.substring(0, at).getBytes(StandardCharsets.UTF_8);
    }

    private static String computeStableId(String text, String source) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            if (source != null) md.update(source.getBytes(StandardCharsets.UTF_8));
            md.update(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    /** Reconstruct from a map (search/passage map fields). Never invents source. */
    public static PassageMaterial fromMap(Map<String, Object> map) {
        String text = map.containsKey("text") ? (String) map.get("text") : "";
        String src = map.containsKey("source") ? (String) map.get("source") : null;
        String rev = map.containsKey("revisionDigest") ? (String) map.get("revisionDigest") : null;
        return new PassageMaterial(text, src, rev);
    }

    /** Serialize to a map suitable for search/passage fields. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("text", originalText);
        if (source != null) map.put("source", source);
        if (revisionDigest != null) map.put("revisionDigest", revisionDigest);
        map.put("stableId", stableId);
        map.put("materialBytes", materialBytes.clone());
        return map;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PassageMaterial that)) return false;
        return Objects.equals(originalText, that.originalText)
            && Objects.equals(source, that.source)
            && Objects.equals(revisionDigest, that.revisionDigest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(originalText, source, revisionDigest);
    }

    @Override
    public String toString() {
        return "PassageMaterial{source=" + source + ", digest=" + revisionDigest + ", id=" + stableId + "}";
    }
}
