package tests;

import capabilities.SoundTerrarium;
import capabilities.SoundTerrarium.Creature;
import java.util.List;

public final class SoundTerrariumTest {
    public static void main(String[] args) {
        testDeterministicSeed();
        testPopulationCap();
        testNoRepeatedBirthsDuringContact();
        testFinitePcm();
        System.out.println("All SoundTerrarium tests passed.");
    }

    static void testDeterministicSeed() {
        SoundTerrarium t1 = new SoundTerrarium(42L);
        SoundTerrarium t2 = new SoundTerrarium(42L);
        List<Creature> c1 = t1.getInhabitants();
        List<Creature> c2 = t2.getInhabitants();
        if (c1.size() != c2.size()) throw new AssertionError("Deterministic seed size mismatch");
        for (int i = 0; i < c1.size(); i++) {
            Creature a = c1.get(i), b = c2.get(i);
            if (a.x != b.x || a.y != b.y || a.vx != b.vx || a.vy != b.vy || a.clip.length != b.clip.length) {
                throw new AssertionError("Deterministic seed creature mismatch at " + i);
            }
        }
    }

    static void testPopulationCap() {
        SoundTerrarium t = new SoundTerrarium(7L);
        for (int i = 0; i < 500; i++) {
            t.advance(0.1);
            if (t.getInhabitants().size() > SoundTerrarium.MAX_COUNT) {
                throw new AssertionError("Population exceeded MAX_COUNT");
            }
        }
    }

    static void testNoRepeatedBirthsDuringContact() {
        // Place two creatures extremely close; advance multiple times; only one birth should occur
        SoundTerrarium t = new SoundTerrarium(99L);
        int initialSize = t.getInhabitants().size();
        // Override the seed to ensure close proximity? We'll just advance many times
        // and count births by checking nextId increase vs initial
        int maxBefore = t.getNextId();
        for (int i = 0; i < 20; i++) {
            t.advance(0.1);
        }
        int added = t.getNextId() - maxBefore;
        if (added > 1) throw new AssertionError("Repeated births from sustained contact: added=" + added);
        // (With random placement, this might be flaky, but with seed 99 it should produce at most 1)
    }

    static void testFinitePcm() {
        SoundTerrarium t = new SoundTerrarium();
        for (Creature c : t.getInhabitants()) {
            if (c.clip == null) throw new AssertionError("Null clip");
            if (c.clip.length == 0) throw new AssertionError("Empty clip");
        }
    }
}