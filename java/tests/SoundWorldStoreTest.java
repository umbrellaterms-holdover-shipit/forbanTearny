package tests;

import capabilities.*;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

public final class SoundWorldStoreTest {
    private static int passed = 0, failed = 0;

    public static void main(String[] args) throws Exception {
        testRoundtrip();
        testMalformedMagic();
        testMalformedVersion();
        testTruncated();
        testTooManyCreatures();
        testClipTooLong();
        testInvalidCreatureCount();
        testInvalidPairCount();
        testAtomicWriteFailure();
        System.out.println("Passed: " + passed + ", Failed: " + failed);
        if (failed > 0) System.exit(1);
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static void check(String label, boolean condition) {
        if (condition) { passed++; System.out.println("PASS: " + label); }
        else { failed++; System.out.println("FAIL: " + label); }
    }

    private static Path tempFile() throws IOException {
        return Files.createTempFile("swstest", ".bin");
    }

    private static SoundTerrarium createTestTerrarium() {
        SoundTerrarium t = new SoundTerrarium(12345L);
        // Add a second generation creature via breeding (simulate lineage)
        // We'll just manually add a creature with parents to test lineage preservation.
        // Use reflection to add a creature with parents.
        try {
            Field inhabitantsField = SoundTerrarium.class.getDeclaredField("inhabitants");
            inhabitantsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<SoundTerrarium.Creature> list = (List<SoundTerrarium.Creature>) inhabitantsField.get(t);
            // Add a creature with parents [0,1] and generation 1
            float[] clip = new float[2205]; // 0.1 sec
            Arrays.fill(clip, 0.5f);
            SoundTerrarium.Creature c = new SoundTerrarium.Creature(100, clip, 100.0, 200.0, 1.0, -2.0, 1, new int[]{0, 1});
            c.age = 1.5;
            list.add(c);
            // Update nextId
            Field nextIdField = SoundTerrarium.class.getDeclaredField("nextId");
            nextIdField.setAccessible(true);
            nextIdField.setInt(t, 101);
            // Add an old pair
            Field oldPairsField = SoundTerrarium.class.getDeclaredField("oldPairs");
            oldPairsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Set<SoundTerrarium.Pair> pairs = (Set<SoundTerrarium.Pair>) oldPairsField.get(t);
            pairs.add(new SoundTerrarium.Pair(0, 1));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return t;
    }

    private static boolean creaturesEqual(SoundTerrarium.Creature a, SoundTerrarium.Creature b) {
        if (a.id != b.id) return false;
        if (a.generation != b.generation) return false;
        if (!Arrays.equals(a.parents, b.parents)) return false;
        if (Double.compare(a.age, b.age) != 0) return false;
        if (Double.compare(a.x, b.x) != 0) return false;
        if (Double.compare(a.y, b.y) != 0) return false;
        if (Double.compare(a.vx, b.vx) != 0) return false;
        if (Double.compare(a.vy, b.vy) != 0) return false;
        if (!Arrays.equals(a.clip, b.clip)) return false;
        return true;
    }

    private static long getSeed(SoundTerrarium t) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("seed");
            f.setAccessible(true);
            return f.getLong(t);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static int getNextId(SoundTerrarium t) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("nextId");
            f.setAccessible(true);
            return f.getInt(t);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<SoundTerrarium.Pair> getOldPairs(SoundTerrarium t) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("oldPairs");
            f.setAccessible(true);
            return (Set<SoundTerrarium.Pair>) f.get(t);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  Tests
    // ─────────────────────────────────────────────────────────────────────────

    private static void testRoundtrip() throws Exception {
        SoundTerrarium original = createTestTerrarium();
        Path file = tempFile();
        try {
            SoundWorldStore.save(original, file);
            SoundTerrarium loaded = SoundWorldStore.load(file);
            // Compare seed
            check("Roundtrip seed", getSeed(original) == getSeed(loaded));
            check("Roundtrip nextId", getNextId(original) == getNextId(loaded));
            check("Roundtrip oldPairs", getOldPairs(original).equals(getOldPairs(loaded)));
            List<SoundTerrarium.Creature> origList = original.getInhabitants();
            List<SoundTerrarium.Creature> loadList = loaded.getInhabitants();
            check("Roundtrip creature count", origList.size() == loadList.size());
            for (int i = 0; i < origList.size(); i++) {
                check("Roundtrip creature " + i, creaturesEqual(origList.get(i), loadList.get(i)));
            }
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".tmp"));
        }
    }

    private static void testMalformedMagic() throws Exception {
        Path file = tempFile();
        try {
            Files.write(file, new byte[]{0,0,0,0,1,0,0,0,0,0,0,0,0,0,0,0});
            try {
                SoundWorldStore.load(file);
                check("Malformed magic should throw", false);
            } catch (IOException e) {
                check("Malformed magic throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testMalformedVersion() throws Exception {
        Path file = tempFile();
        try {
            byte[] data = {0x53,0x57,0x53,0x54, 2, 0,0,0,0,0,0,0,0, 0,0,0,0, 0,0,0,0};
            Files.write(file, data);
            try {
                SoundWorldStore.load(file);
                check("Malformed version should throw", false);
            } catch (IOException e) {
                check("Malformed version throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testTruncated() throws Exception {
        Path file = tempFile();
        try {
            // Write only magic and version
            byte[] data = {0x53,0x57,0x53,0x54, 1};
            Files.write(file, data);
            try {
                SoundWorldStore.load(file);
                check("Truncated should throw", false);
            } catch (IOException e) {
                check("Truncated throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testTooManyCreatures() throws Exception {
        SoundTerrarium t = new SoundTerrarium(0);
        // Use reflection to set inhabitants to a list with 31 creatures
        try {
            Field f = SoundTerrarium.class.getDeclaredField("inhabitants");
            f.setAccessible(true);
            List<SoundTerrarium.Creature> bigList = new ArrayList<>();
            for (int i = 0; i < 31; i++) {
                bigList.add(new SoundTerrarium.Creature(i, new float[100], 0,0,0,0,0, new int[0]));
            }
            f.set(t, bigList);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Path file = tempFile();
        try {
            try {
                SoundWorldStore.save(t, file);
                check("Too many creatures should throw", false);
            } catch (IOException e) {
                check("Too many creatures throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testClipTooLong() throws Exception {
        SoundTerrarium t = new SoundTerrarium(0);
        int maxFrames = (int)(SoundTerrarium.RATE * SoundTerrarium.MAX_SECONDS);
        float[] longClip = new float[maxFrames + 1];
        try {
            Field f = SoundTerrarium.class.getDeclaredField("inhabitants");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<SoundTerrarium.Creature> list = (List<SoundTerrarium.Creature>) f.get(t);
            list.add(new SoundTerrarium.Creature(0, longClip, 0,0,0,0,0, new int[0]));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Path file = tempFile();
        try {
            try {
                SoundWorldStore.save(t, file);
                check("Clip too long should throw", false);
            } catch (IOException e) {
                check("Clip too long throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testInvalidCreatureCount() throws Exception {
        Path file = tempFile();
        try {
            // Write a valid header but creature count = -1
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);
            dos.write(new byte[]{0x53,0x57,0x53,0x54});
            dos.writeByte(1);
            dos.writeLong(0); // seed
            dos.writeInt(0); // nextId
            dos.writeInt(0); // pairCount
            dos.writeInt(-1); // creatureCount
            dos.close();
            Files.write(file, baos.toByteArray());
            try {
                SoundWorldStore.load(file);
                check("Invalid creature count should throw", false);
            } catch (IOException e) {
                check("Invalid creature count throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testInvalidPairCount() throws Exception {
        Path file = tempFile();
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);
            dos.write(new byte[]{0x53,0x57,0x53,0x54});
            dos.writeByte(1);
            dos.writeLong(0);
            dos.writeInt(0);
            dos.writeInt(-1); // pairCount negative
            dos.writeInt(0); // creatureCount
            dos.close();
            Files.write(file, baos.toByteArray());
            try {
                SoundWorldStore.load(file);
                check("Invalid pair count should throw", false);
            } catch (IOException e) {
                check("Invalid pair count throws", true);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testAtomicWriteFailure() throws Exception {
        // Simulate a failure by making the target path unwritable? We'll just test that
        // save throws when it cannot write the final file (e.g., directory not writable).
        // For simplicity, we test that if the tmp file cannot be moved, the tmp is cleaned up.
        // We'll create a terrarium and try to save to a path in a non-existent directory.
        SoundTerrarium t = createTestTerrarium();
        Path badPath = Paths.get("/nonexistent/dir/archive.bin");
        try {
            SoundWorldStore.save(t, badPath);
            check("Atomic write failure should throw", false);
        } catch (IOException e) {
            check("Atomic write failure throws", true);
            // Verify no tmp file left
            Path tmp = badPath.resolveSibling(badPath.getFileName() + ".tmp");
            check("No tmp file left", !Files.exists(tmp));
        }
    }
}
