package capabilities;

import java.util.*;

public final class SoundTerrarium {
    public static final int WIDTH = 920;
    public static final int HEIGHT = 650;
    public static final int START_COUNT = 10;
    public static final int MAX_COUNT = 30;
    public static final double TOUCH = 33.0;
    public static final int RATE = 22050;
    public static final double BREED_AGE = 2.0;
    public static final double MAX_SECONDS = 1.5;

    private final Random rng;
    private final List<Creature> inhabitants;
    private int nextId;
    private Set<Pair> oldPairs;

    public static final class Creature {
        public final int id;
        public final float[] clip;
        public double x, y;
        public double vx, vy;
        public final int generation;
        public final int[] parents;
        public double age;

        public Creature(int id, float[] clip, double x, double y, double vx, double vy, int generation, int[] parents) {
            this.id = id;
            this.clip = clip;
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.generation = generation;
            this.parents = parents;
            this.age = 0;
        }
    }

    public static final class Pair {
        public final int a, b;
        public Pair(int a, int b) {
            this.a = Math.min(a, b);
            this.b = Math.max(a, b);
        }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Pair p)) return false;
            return a == p.a && b == p.b;
        }
        @Override public int hashCode() { return a * 31 + b; }
    }

    public SoundTerrarium(long seed) {
        this.rng = new Random(seed);
        this.inhabitants = new ArrayList<>();
        this.nextId = 0;
        this.oldPairs = new HashSet<>();
        seedWorld();
    }

    public SoundTerrarium() {
        this(0);
    }

    private void seedWorld() {
        for (int i = 0; i < START_COUNT; i++) {
            double freq = 130 + rng.nextDouble() * 370;
            int frames = (int)(RATE * (0.2 + rng.nextDouble() * 0.28));
            float[] clip = generateTone(freq, frames);
            double x = 50 + rng.nextDouble() * (WIDTH - 100);
            double y = 55 + rng.nextDouble() * (HEIGHT - 150);
            double angle = rng.nextDouble() * 2 * Math.PI;
            double speed = 17 + rng.nextDouble() * 35;
            double vx = Math.cos(angle) * speed;
            double vy = Math.sin(angle) * speed;
            inhabitants.add(new Creature(nextId++, clip, x, y, vx, vy, 0, new int[0]));
        }
    }

    private float[] generateTone(double freq, int frames) {
        float[] samples = new float[frames];
        for (int i = 0; i < frames; i++) {
            double t = i / (double) RATE;
            double fundamental = Math.sin(2 * Math.PI * freq * t);
            double overtone = 0.25 * Math.sin(2 * Math.PI * freq * 2 * t);
            double envelope = Math.sin(Math.PI * i / frames);
            samples[i] = (float)((fundamental + overtone) * envelope);
        }
        float peak = 0;
        for (float s : samples) peak = Math.max(peak, Math.abs(s));
        if (peak > 0) {
            float scale = 0.7f / peak;
            for (int i = 0; i < frames; i++) samples[i] *= scale;
        }
        int fade = Math.min((int)(0.012 * RATE), frames / 2);
        if (fade > 0) {
            for (int i = 0; i < fade; i++) {
                float ramp = (float) i / fade;
                samples[i] *= ramp;
                samples[frames - 1 - i] *= ramp;
            }
        }
        return samples;
    }

    public List<Creature> getInhabitants() {
        return Collections.unmodifiableList(inhabitants);
    }

    public int getNextId() {
        return nextId;
    }

    public void advance(double dt) {
        double lowX = 24, highX = WIDTH - 24;
        double lowY = 24, highY = HEIGHT - 75;

        for (Creature c : inhabitants) {
            c.age += dt;
            c.x += c.vx * dt;
            c.y += c.vy * dt;
            if (c.x < lowX || c.x > highX) {
                c.x = Math.max(lowX, Math.min(highX, c.x));
                c.vx *= -1;
            }
            if (c.y < lowY || c.y > highY) {
                c.y = Math.max(lowY, Math.min(highY, c.y));
                c.vy *= -1;
            }
        }

        Set<Pair> newContacts = new HashSet<>();
        List<Creature> born = new ArrayList<>();

        for (int i = 0; i < inhabitants.size(); i++) {
            Creature a = inhabitants.get(i);
            for (int j = i + 1; j < inhabitants.size(); j++) {
                Creature b = inhabitants.get(j);
                double dx = a.x - b.x;
                double dy = a.y - b.y;
                double dist = Math.sqrt(dx * dx + dy * dy);
                if (dist > TOUCH) continue;
                Pair pair = new Pair(a.id, b.id);
                newContacts.add(pair);
                if (oldPairs.contains(pair) || inhabitants.size() + born.size() >= MAX_COUNT || Math.min(a.age, b.age) < BREED_AGE) continue;
                // Crossfade clips and shift speed
                float[] childClip = crossfadeAndShift(a.clip, b.clip, rng);
                double childX = (a.x + b.x) / 2;
                double childY = (a.y + b.y) / 2;
                double childAngle = rng.nextDouble() * 2 * Math.PI;
                double childSpeed = 17 + rng.nextDouble() * 35;
                int childGen = Math.max(a.generation, b.generation) + 1;
                int[] childParents = new int[]{a.id, b.id};
                born.add(new Creature(nextId++, childClip, childX, childY, Math.cos(childAngle) * childSpeed, Math.sin(childAngle) * childSpeed, childGen, childParents));
            }
        }
        oldPairs = newContacts;
        inhabitants.addAll(born);
    }

    private float[] crossfadeAndShift(float[] clipA, float[] clipB, Random rng) {
        // Simple crossfade: average with fade-in/out for shorter clip, then speed shift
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
        // Speed shift via resampling
        double factor = 0.85 + rng.nextDouble() * 0.33;
        int newLen = (int)(outLen / factor);
        float[] shifted = new float[newLen];
        for (int i = 0; i < newLen; i++) {
            double src = i * factor;
            int s = (int) src;
            if (s >= outLen - 1) {
                shifted[i] = out[outLen - 1];
            } else {
                double t = src - s;
                shifted[i] = (float)AudioMath.blend(out[s],out[s + 1],t);
            }
        }
        return shifted;
    }

    public Set<Integer> getTouchedIds(double playerX, double playerY) {
        Set<Integer> touched = new HashSet<>();
        for (Creature c : inhabitants) {
            double dx = c.x - playerX;
            double dy = c.y - playerY;
            if (Math.sqrt(dx * dx + dy * dy) <= TOUCH) {
                touched.add(c.id);
            }
        }
        return touched;
    }

    public void reset() {
        inhabitants.clear();
        nextId = 0;
        oldPairs.clear();
        seedWorld();
    }
}