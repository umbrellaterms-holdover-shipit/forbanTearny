package capabilities;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Random;

public final class SoundLineage {
    public static final int RATE = SoundTerrarium.RATE;
    public static final double MAX_SECONDS = SoundTerrarium.MAX_SECONDS;
    public static final int MAX_FRAMES = (int)(RATE * MAX_SECONDS);

    public static final class SoundSpecimen {
        private final float[] clip;
        private final int[] parents;
        private final int generation;
        private final byte[] hash;

        public SoundSpecimen(float[] clip, int[] parents, int generation) {
            this.clip = clip.clone();
            this.parents = parents.clone();
            this.generation = generation;
            this.hash = computeHash(this.clip);
        }

        public float[] clip() { return clip.clone(); }
        public int[] parents() { return parents.clone(); }
        public int generation() { return generation; }
        public byte[] hash() { return hash.clone(); }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof SoundSpecimen s)) return false;
            return generation == s.generation && Arrays.equals(parents, s.parents) && Arrays.equals(hash, s.hash);
        }

        @Override
        public int hashCode() {
            return 31 * generation + Arrays.hashCode(hash);
        }
    }

    public static SoundSpecimen capture(SoundTerrarium.Creature creature) {
        return new SoundSpecimen(creature.clip, creature.parents, creature.generation);
    }

    public static SoundSpecimen select(SoundTerrarium terrarium, int creatureId) {
        for (SoundTerrarium.Creature c : terrarium.getInhabitants()) {
            if (c.id == creatureId) {
                return capture(c);
            }
        }
        throw new IllegalArgumentException("Creature with id " + creatureId + " not found");
    }

    public static SoundSpecimen breed(SoundSpecimen parentA, SoundSpecimen parentB) {
        long seed = 0;
        byte[] ha = parentA.hash();
        byte[] hb = parentB.hash();
        for (int i = 0; i < Math.min(8, ha.length); i++) {
            seed = (seed << 8) | (ha[i] & 0xFF);
        }
        for (int i = 0; i < Math.min(8, hb.length); i++) {
            seed = (seed << 8) | (hb[i] & 0xFF);
        }
        float[] childClip = crossfadeAndShift(parentA.clip(), parentB.clip(), seed);
        int childGen = Math.max(parentA.generation, parentB.generation) + 1;
        int[] childParents = new int[]{parentA.hashCode(), parentB.hashCode()};
        return new SoundSpecimen(childClip, childParents, childGen);
    }

    private static float[] crossfadeAndShift(float[] clipA, float[] clipB, long seed) {
        Random rng = new Random(seed);
        int minLen = Math.min(clipA.length, clipB.length);
        int overlap = Math.min(minLen, (int)(40 * RATE / 1000.0));
        int outLen = clipA.length + clipB.length - overlap;
        float[] out = new float[outLen];
        System.arraycopy(clipA, 0, out, 0, clipA.length);
        for (int i = 0; i < overlap; i++) {
            float fade = (float) i / overlap;
            int idxB = clipB.length - overlap + i;
            if (idxB >= 0 && idxB < clipB.length) {
                out[clipA.length - overlap + i] = (1 - fade) * out[clipA.length - overlap + i] + fade * clipB[idxB];
            }
        }
        System.arraycopy(clipB, 0, out, clipA.length, clipB.length);
        double factor = 0.85 + rng.nextDouble() * 0.33;
        int newLen = (int)(outLen / factor);
        if (newLen > MAX_FRAMES) {
            newLen = MAX_FRAMES;
        }
        float[] shifted = new float[newLen];
        for (int i = 0; i < newLen; i++) {
            double src = i * factor;
            int s = (int) src;
            if (s >= outLen - 1) {
                shifted[i] = out[outLen - 1];
            } else {
                double t = src - s;
                shifted[i] = (float)((1 - t) * out[s] + t * out[s + 1]);
            }
        }
        return shifted;
    }

    private static byte[] computeHash(float[] samples) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (float f : samples) {
                int bits = Float.floatToIntBits(f);
                md.update((byte)(bits >> 24));
                md.update((byte)(bits >> 16));
                md.update((byte)(bits >> 8));
                md.update((byte)bits);
            }
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }
}
