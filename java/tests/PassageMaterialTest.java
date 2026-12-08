import capabilities.PassageMaterial;
import java.util.Objects;

public class PassageMaterialTest {
    public static void main(String[] args) {
        // 1. Basic identity
        var m = PassageMaterial.of("hello");
        assertEqual("hello", m.originalText(), "original text");
        assertEqual("hello".getBytes(java.nio.charset.StandardCharsets.UTF_8), m.materialBytes(), "material bytes");
        
        // 2. Unicode
        String unicode = "\u00E9A\uD83D\uDE00";
        var m2 = PassageMaterial.of(unicode);
        assertEqual(unicode, m2.originalText(), "unicode original");
        assertEqual(unicode.getBytes(java.nio.charset.StandardCharsets.UTF_8), m2.materialBytes(), "unicode material");
        
        // 3. Truncation
        String longText = "a".repeat(10000);
        var m3 = PassageMaterial.of(longText);
        assertEqual(longText, m3.originalText(), "long original preserved");
        assertTrue(m3.materialBytes().length <= 8192, "material truncated <=8192");
        assertEqual(8192, m3.materialBytes().length, "truncated length 8192");
        for (int i = 0; i < 8192; i++) {
            if (m3.materialBytes()[i] != (byte)'a')
                throw new AssertionError("byte at " + i + " not 'a'");
        }
        
        // 4. Invalid input
        try {
            PassageMaterial.of(null);
            throw new AssertionError("should have thrown");
        } catch (IllegalArgumentException e) {
            // expected
        }
        
        // 5. Equality
        var m4a = PassageMaterial.of("same", "source");
        var m4b = PassageMaterial.of("same", "source");
        assertTrue(m4a.equals(m4b), "equal instances");
        assertEqual(m4a.hashCode(), m4b.hashCode(), "hash codes");
        
        // 6. Map roundtrip
        var m5 = PassageMaterial.of("map test", "src", "rev");
        var map = m5.toMap();
        var m5back = PassageMaterial.fromMap(map);
        assertEqual(m5, m5back, "map roundtrip");
        
        // 7. Source and revision retained
        var m6 = PassageMaterial.of("test", "mySource", "myDigest");
        assertEqual("mySource", m6.source(), "source retained");
        assertEqual("myDigest", m6.revisionDigest(), "revision digest retained");
        
        // 8. Stable ID deterministic
        var m7a = PassageMaterial.of("stable");
        var m7b = PassageMaterial.of("stable");
        assertEqual(m7a.stableId(), m7b.stableId(), "stable id same for same text");
        
        System.out.println("All PassageMaterial tests passed.");
    }
    
    static void assertEqual(Object expected, Object actual, String msg) {
        if (!Objects.deepEquals(expected, actual))
            throw new AssertionError(msg + ": expected " + expected + " but got " + actual);
    }
    
    static void assertEqual(int expected, int actual, String msg) {
        if (expected != actual)
            throw new AssertionError(msg + ": expected " + expected + " but got " + actual);
    }
    
    static void assertTrue(boolean condition, String msg) {
        if (!condition) throw new AssertionError(msg);
    }
}
