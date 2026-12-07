package capabilities;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class GenomeLineage {
    private static final int MAX_BYTES = 8192;
    private static final int MAX_SOURCE_LENGTH = 256;
    private static final int MAX_RECIPE_LENGTH = 256;
    private static final int MAX_TOTAL_BYTES = 65536;

    private final List<Specimen> specimens;
    private final Map<String, Specimen> idMap;
    private final int maxSize;
    private int currentIndex;
    private int totalBytes;

    public GenomeLineage(int maxSize) {
        if (maxSize < 1) throw new IllegalArgumentException("maxSize must be at least 1");
        this.maxSize = maxSize;
        this.specimens = new ArrayList<>();
        this.idMap = new HashMap<>();
        this.currentIndex = -1;
        this.totalBytes = 0;
    }

    public int size() { return specimens.size(); }
    public int maxSize() { return maxSize; }
    public boolean isEmpty() { return specimens.isEmpty(); }

    public Specimen addRoot(byte[] bytes, String source, String recipe, int seed) {
        return addSpecimen(bytes, Collections.emptyList(), source, recipe, seed);
    }

    public Specimen branch(String recipe, int seed) {
        if (currentIndex < 0) throw new IllegalStateException("No current specimen");
        Specimen cur = specimens.get(currentIndex);
        return addSpecimen(cur.bytes(), List.of(cur.id()), cur.source(), recipe, seed);
    }

    public Specimen addSpecimen(byte[] bytes, List<String> parentIds, String source, String recipe, int seed) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Bytes exceed maximum: " + bytes.length);
        if (source != null && source.length() > MAX_SOURCE_LENGTH) throw new IllegalArgumentException("Source exceeds maximum length: " + source.length());
        if (recipe != null && recipe.length() > MAX_RECIPE_LENGTH) throw new IllegalArgumentException("Recipe exceeds maximum length: " + recipe.length());
        if (totalBytes + bytes.length > MAX_TOTAL_BYTES) throw new IllegalArgumentException("Total bytes would exceed maximum: " + (totalBytes + bytes.length));
        Set<String> existingIds = new HashSet<>();
        for (Specimen s : specimens) existingIds.add(s.id());
        for (String pid : parentIds) {
            if (!existingIds.contains(pid)) throw new IllegalArgumentException("Invalid parent: " + pid);
        }
        if (specimens.size() >= maxSize) throw new IllegalStateException("Lineage cap reached: " + maxSize);
        Specimen spec = Specimen.create(bytes, parentIds, source, recipe, seed);
        if (idMap.containsKey(spec.id())) {
            Specimen existing = idMap.get(spec.id());
            currentIndex = specimens.indexOf(existing);
            return existing;
        }
        specimens.add(spec);
        idMap.put(spec.id(), spec);
        totalBytes += bytes.length;
        currentIndex = specimens.size() - 1;
        return spec;
    }

    public boolean select(String id) {
        for (int i = 0; i < specimens.size(); i++) {
            if (specimens.get(i).id().equals(id)) {
                currentIndex = i;
                return true;
            }
        }
        return false;
    }

    public boolean back() {
        if (currentIndex < 0) return false;
        Specimen cur = specimens.get(currentIndex);
        List<String> parents = cur.parentIds();
        if (parents.isEmpty()) return false;
        String parentId = parents.get(0);
        return select(parentId);
    }

    public boolean forward() {
        if (currentIndex < 0) return false;
        Specimen cur = specimens.get(currentIndex);
        for (int i = currentIndex + 1; i < specimens.size(); i++) {
            Specimen s = specimens.get(i);
            if (s.parentIds().contains(cur.id())) {
                currentIndex = i;
                return true;
            }
        }
        return false;
    }

    public Specimen current() {
        if (currentIndex < 0) throw new IllegalStateException("No current specimen");
        return specimens.get(currentIndex);
    }

    public List<Specimen> all() {
        return List.copyOf(specimens);
    }

    public static final class Specimen {
        private final String id;
        private final byte[] bytes;
        private final List<String> parentIds;
        private final String source;
        private final String recipe;
        private final int seed;

        private Specimen(String id, byte[] bytes, List<String> parentIds, String source, String recipe, int seed) {
            this.id = id;
            this.bytes = bytes.clone();
            this.parentIds = List.copyOf(parentIds);
            this.source = source;
            this.recipe = recipe;
            this.seed = seed;
        }

        public static Specimen create(byte[] bytes, List<String> parentIds, String source, String recipe, int seed) {
            String id = computeId(bytes, parentIds, source, recipe, seed);
            return new Specimen(id, bytes, parentIds, source, recipe, seed);
        }

        private static String computeId(byte[] bytes, List<String> parentIds, String source, String recipe, int seed) {
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                DataOutputStream dos = new DataOutputStream(baos);
                dos.writeUTF("GenomeLineage-v1");
                dos.writeInt(bytes.length);
                dos.write(bytes);
                dos.writeInt(parentIds.size());
                for (String pid : parentIds) {
                    dos.writeUTF(pid != null ? pid : "null");
                }
                if (source != null) {
                    dos.writeBoolean(true);
                    dos.writeUTF(source);
                } else {
                    dos.writeBoolean(false);
                }
                if (recipe != null) {
                    dos.writeBoolean(true);
                    dos.writeUTF(recipe);
                } else {
                    dos.writeBoolean(false);
                }
                dos.writeInt(seed);
                dos.flush();
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                md.update(baos.toByteArray());
                return HexFormat.of().formatHex(md.digest());
            } catch (NoSuchAlgorithmException | IOException e) {
                throw new AssertionError(e);
            }
        }

        public String id() { return id; }
        public byte[] bytes() { return bytes.clone(); }
        public List<String> parentIds() { return parentIds; }
        public String source() { return source; }
        public String recipe() { return recipe; }
        public int seed() { return seed; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Specimen that)) return false;
            return id.equals(that.id);
        }

        @Override
        public int hashCode() { return id.hashCode(); }

        @Override
        public String toString() {
            return "Specimen{id=" + id + ", source=" + source + ", recipe=" + recipe + "}";
        }
    }
}
