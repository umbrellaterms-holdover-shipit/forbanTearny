package capabilities;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class ByteMaterial {
    public static final int MAX_BYTES = 16 * 1024 * 1024;
    private ByteMaterial() {}

    public static byte[] read(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            byte[] data = in.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("File exceeds 16 MiB limit");
            return data;
        }
    }

    public static long[] histogram(byte[] data, int from, int to) {
        if (from < 0 || to < from || to > data.length) throw new IndexOutOfBoundsException();
        long[] counts = new long[256];
        for (int i = from; i < to; i++) counts[data[i] & 255]++;
        return counts;
    }

    public static byte[] sample() {
        byte[] data = new byte[4096];
        byte[] text = "A small machine made of words and numbers.\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int i = 0; i < 2048; i++) data[i] = text[i % text.length];
        for (int i = 2048; i < 3072; i++) data[i] = (byte) i;
        Arrays.fill(data, 3072, data.length, (byte) 0);
        return data;
    }

    public static String hex(byte[] data, int from, int to) {
        if (from < 0 || to < from || to > data.length) throw new IndexOutOfBoundsException();
        StringBuilder out = new StringBuilder();
        for (int i = from; i < to; i += 16) {
            out.append(String.format("%08X  ", i));
            for (int j = i; j < i + 16; j++) out.append(j < to ? String.format("%02X ", data[j] & 255) : "   ");
            out.append("  ");
            for (int j = i; j < Math.min(i + 16, to); j++) {
                int v = data[j] & 255;
                out.append(v >= 32 && v <= 126 ? (char) v : '.');
            }
            out.append('\n');
        }
        return out.toString();
    }
}
