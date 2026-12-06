import capabilities.ByteMaterial;
import java.nio.file.*;
import java.io.IOException;

public final class ByteMaterialTest {
    public static void main(String[] args) throws Exception {
        byte[] bytes = {0, 0, 65, (byte) 255};
        long[] counts = ByteMaterial.histogram(bytes, 0, bytes.length);
        check(counts[0] == 2 && counts[65] == 1 && counts[255] == 1);
        check(ByteMaterial.histogram(bytes, 1, 3)[0] == 1);
        check(ByteMaterial.histogram(bytes, 0, 0)[0] == 0);
        check(ByteMaterial.hex(bytes, 2, 4).startsWith("00000002  41 FF"));
        check(ByteMaterial.hex(bytes, 2, 4).endsWith("A.\n"));
        check(ByteMaterial.sample().length == 4096);
        try { ByteMaterial.histogram(bytes, 0, 5); throw new AssertionError(); } catch (IndexOutOfBoundsException expected) {}
        Path file = Files.createTempFile("byte-material", ".bin");
        try {
            Files.write(file, bytes); check(java.util.Arrays.equals(bytes, ByteMaterial.read(file)));
            Files.write(file, new byte[0]); check(ByteMaterial.read(file).length == 0);
            try (var out = new java.io.RandomAccessFile(file.toFile(), "rw")) { out.setLength(ByteMaterial.MAX_BYTES + 1L); }
            try { ByteMaterial.read(file); throw new AssertionError(); } catch (IOException expected) {}
        } finally { Files.deleteIfExists(file); }
        System.out.println("ByteMaterialTest passed");
    }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}
