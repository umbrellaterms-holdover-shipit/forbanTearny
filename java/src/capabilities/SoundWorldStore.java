package capabilities;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

/**
 * Versioned bounded local archive for SoundTerrarium snapshots.
 * Stores exact PCM, seed, position, velocity, generation, parents, age,
 * nextId and oldPairs.  Atomic writes, strict size and count limits.
 * No implicit audio playback.
 */
public final class SoundWorldStore {
    private static final byte[] MAGIC = {0x53, 0x57, 0x53, 0x54}; // "SWST"
    private static final byte VERSION = 1;
    private static final int MAX_FILE_SIZE = 16 * 1024 * 1024; // 16 MiB
    private static final int MAX_CREATURES = SoundTerrarium.MAX_COUNT;
    private static final int MAX_CLIP_FRAMES = (int) (SoundTerrarium.RATE * SoundTerrarium.MAX_SECONDS);

    private SoundWorldStore() { }

    // ─────────────────────────────────────────────────────────────────────────
    //  Save
    // ─────────────────────────────────────────────────────────────────────────

    public static void save(SoundTerrarium terrarium, Path path) throws IOException {
        List<SoundTerrarium.Creature> creatures = terrarium.getInhabitants();
        if (creatures.size() > MAX_CREATURES)
            throw new IOException("Too many creatures: " + creatures.size() + " (max " + MAX_CREATURES + ")");
        for (SoundTerrarium.Creature c : creatures)
            if (c.clip.length > MAX_CLIP_FRAMES)
                throw new IOException("Creature " + c.id + " clip too long: " + c.clip.length + " frames (max " + MAX_CLIP_FRAMES + ")");

        long seed = readSeed(terrarium);
        int nextId = readNextId(terrarium);
        Set<SoundTerrarium.Pair> oldPairs = readOldPairs(terrarium);

        ByteArrayOutputStream baos = new ByteArrayOutputStream(65536);
        try (DataOutputStream dos = new DataOutputStream(baos)) {
            dos.write(MAGIC);
            dos.writeByte(VERSION);
            dos.writeLong(seed);
            dos.writeInt(nextId);
            dos.writeInt(oldPairs.size());
            for (SoundTerrarium.Pair p : oldPairs) {
                dos.writeInt(p.a);
                dos.writeInt(p.b);
            }
            dos.writeInt(creatures.size());
            for (SoundTerrarium.Creature c : creatures) {
                dos.writeInt(c.id);
                dos.writeInt(c.generation);
                dos.writeInt(c.parents.length);
                for (int p : c.parents) dos.writeInt(p);
                dos.writeDouble(c.age);
                dos.writeDouble(c.x);
                dos.writeDouble(c.y);
                dos.writeDouble(c.vx);
                dos.writeDouble(c.vy);
                NativeAudio.Clip clip = new NativeAudio.Clip(c.clip, SoundTerrarium.RATE, 1);
                byte[] pcm = NativeAudio.encode(clip, 0, clip.frames(), 1.0);
                dos.writeInt(clip.frames());
                dos.write(pcm);
            }
        }
        byte[] data = baos.toByteArray();
        if (data.length > MAX_FILE_SIZE)
            throw new IOException("Archive too large: " + data.length + " bytes (max " + MAX_FILE_SIZE + ")");

        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw new IOException("Failed to atomically replace archive", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  Load
    // ─────────────────────────────────────────────────────────────────────────

    public static SoundTerrarium load(Path path) throws IOException {
        byte[] data = Files.readAllBytes(path);
        if (data.length > MAX_FILE_SIZE)
            throw new IOException("Archive too large: " + data.length + " bytes (max " + MAX_FILE_SIZE + ")");
        if (data.length < 4 + 1 + 8 + 4 + 4)
            throw new IOException("Truncated archive");

        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data))) {
            byte[] magic = new byte[4];
            dis.readFully(magic);
            if (!Arrays.equals(magic, MAGIC))
                throw new IOException("Invalid magic number");
            byte ver = dis.readByte();
            if (ver != VERSION)
                throw new IOException("Unsupported version: " + ver);
            long seed = dis.readLong();
            int nextId = dis.readInt();
            int pairCount = dis.readInt();
            if (pairCount < 0 || pairCount > MAX_CREATURES * (MAX_CREATURES - 1) / 2)
                throw new IOException("Invalid oldPairs count: " + pairCount);
            Set<SoundTerrarium.Pair> oldPairs = new HashSet<>();
            for (int i = 0; i < pairCount; i++) {
                int a = dis.readInt();
                int b = dis.readInt();
                oldPairs.add(new SoundTerrarium.Pair(a, b));
            }
            int creatureCount = dis.readInt();
            if (creatureCount < 0 || creatureCount > MAX_CREATURES)
                throw new IOException("Invalid creature count: " + creatureCount);
            List<SoundTerrarium.Creature> creatures = new ArrayList<>(creatureCount);
            for (int i = 0; i < creatureCount; i++) {
                int id = dis.readInt();
                int generation = dis.readInt();
                int parentCount = dis.readInt();
                if (parentCount != 0 && parentCount != 2)
                    throw new IOException("Invalid parent count: " + parentCount);
                int[] parents = new int[parentCount];
                for (int j = 0; j < parentCount; j++) parents[j] = dis.readInt();
                double age = dis.readDouble();
                double x = dis.readDouble();
                double y = dis.readDouble();
                double vx = dis.readDouble();
                double vy = dis.readDouble();
                int frames = dis.readInt();
                if (frames < 0 || frames > MAX_CLIP_FRAMES)
                    throw new IOException("Invalid clip frame count: " + frames);
                byte[] pcm = new byte[frames * 2];
                dis.readFully(pcm);
                NativeAudio.Clip clip = NativeAudio.decode(pcm, SoundTerrarium.RATE, 1);
                if (clip.samples().length != frames)
                    throw new IOException("Clip frame count mismatch after decode");
                SoundTerrarium.Creature cr = new SoundTerrarium.Creature(id, clip.samples(), x, y, vx, vy, generation, parents);
                cr.age = age;
                creatures.add(cr);
            }
            // Reconstruct terrarium
            SoundTerrarium terrarium = new SoundTerrarium(seed);
            writeInhabitants(terrarium, creatures);
            writeNextId(terrarium, nextId);
            writeOldPairs(terrarium, oldPairs);
            return terrarium;
        } catch (EOFException e) {
            throw new IOException("Truncated archive", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  Reflection helpers for private fields of SoundTerrarium
    // ─────────────────────────────────────────────────────────────────────────

    private static long readSeed(SoundTerrarium t) {
        // Try public getSeed() first, then reflect field "seed"
        try {
            return (long) SoundTerrarium.class.getMethod("getSeed").invoke(t);
        } catch (Exception ignored) { }
        try {
            Field f = SoundTerrarium.class.getDeclaredField("seed");
            f.setAccessible(true);
            return f.getLong(t);
        } catch (Exception e) {
            return 0L; // fallback
        }
    }

    private static int readNextId(SoundTerrarium t) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("nextId");
            f.setAccessible(true);
            return f.getInt(t);
        } catch (Exception e) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<SoundTerrarium.Pair> readOldPairs(SoundTerrarium t) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("oldPairs");
            f.setAccessible(true);
            return (Set<SoundTerrarium.Pair>) f.get(t);
        } catch (Exception e) {
            return new HashSet<>();
        }
    }

    private static void writeInhabitants(SoundTerrarium t, List<SoundTerrarium.Creature> list) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("inhabitants");
            f.setAccessible(true);
            f.set(t, list);
        } catch (Exception e) {
            throw new RuntimeException("Cannot restore inhabitants", e);
        }
    }

    private static void writeNextId(SoundTerrarium t, int id) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("nextId");
            f.setAccessible(true);
            f.setInt(t, id);
        } catch (Exception e) {
            throw new RuntimeException("Cannot restore nextId", e);
        }
    }

    private static void writeOldPairs(SoundTerrarium t, Set<SoundTerrarium.Pair> pairs) {
        try {
            Field f = SoundTerrarium.class.getDeclaredField("oldPairs");
            f.setAccessible(true);
            f.set(t, pairs);
        } catch (Exception e) {
            throw new RuntimeException("Cannot restore oldPairs", e);
        }
    }
}
