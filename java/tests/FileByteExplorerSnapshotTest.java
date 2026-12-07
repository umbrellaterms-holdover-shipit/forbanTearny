package toys;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class FileByteExplorerSnapshotTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        Path path = Files.createTempFile("byte-explorer-", ".bin");
        try {
            byte[] original = {0, 0, 1, (byte) 255, (byte) 255, 17};
            Files.write(path, original);
            var snapshot = FileByteExplorer.Snapshot.read(path);
            check(Arrays.equals(original, snapshot.bytes()), "Loaded bytes changed");
            long[] counts = snapshot.histogram();
            check(counts.length == 256 && counts[0] == 2 && counts[1] == 1
                && counts[255] == 2 && counts[17] == 1, "Histogram mismatch");
            check(Arrays.stream(counts).sum() == original.length, "Missing bytes");
            Files.write(path, new byte[0]);
            var empty = FileByteExplorer.Snapshot.read(path);
            check(empty.bytes().length == 0 && Arrays.stream(empty.histogram()).sum() == 0,
                "Empty file should have an empty histogram");
            check(Arrays.equals(original, snapshot.bytes()), "Earlier snapshot changed");
        } finally {
            Files.deleteIfExists(path);
        }
        System.out.println("File byte explorer snapshot passed");
    }
}
