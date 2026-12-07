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
        SoundTerrarium t = new SoundTerrarium(99L);
        List<Creature> creatures=t.getInhabitants();
        int initialSize=creatures.size();
        for(int i=0;i<initialSize;i++){
            Creature c=creatures.get(i);c.x=100+80*(i%5);c.y=100+100*(i/5);
            c.vx=c.vy=0;c.age=SoundTerrarium.BREED_AGE;
        }
        Creature a=creatures.get(0),b=creatures.get(1);b.x=a.x;b.y=a.y;
        float[] left=a.clip.clone(),right=b.clip.clone();
        t.advance(0);
        if(creatures.size()!=initialSize+1)throw new AssertionError("Contact must produce a child");
        Creature child=creatures.get(initialSize);
        if(child.generation!=1||!java.util.Arrays.equals(child.parents,new int[]{a.id,b.id}))throw new AssertionError("Child lineage");
        int overlap=Math.min(Math.min(left.length,right.length),(int)(40*SoundTerrarium.RATE/1000.0));
        int joined=left.length+right.length-overlap;
        if(child.clip.length<(int)(joined/1.18)||child.clip.length>(int)(joined/.85))throw new AssertionError("Overlap and speed-shift length");
        for(float x:child.clip)if(!Float.isFinite(x))throw new AssertionError("Nonfinite offspring sample");
        if(!java.util.Arrays.equals(left,a.clip)||!java.util.Arrays.equals(right,b.clip))throw new AssertionError("Parents modified");
        for(int i=0;i<20;i++)t.advance(0);
        if(creatures.size()!=initialSize+1)throw new AssertionError("Repeated births during contact");
    }

    static void testFinitePcm() {
        SoundTerrarium t = new SoundTerrarium();
        for (Creature c : t.getInhabitants()) {
            if (c.clip == null) throw new AssertionError("Null clip");
            if (c.clip.length == 0) throw new AssertionError("Empty clip");
        }
    }
}