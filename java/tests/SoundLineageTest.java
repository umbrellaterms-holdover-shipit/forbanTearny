package capabilities;

import java.util.Arrays;

public final class SoundLineageTest {
    public static void main(String[] args) {
        SoundTerrarium terrarium = new SoundTerrarium(42);
        SoundTerrarium.Creature first = terrarium.getInhabitants().get(0);
        SoundLineage.SoundSpecimen specimen = SoundLineage.capture(first);

        float[] originalClip = first.clip;
        float[] specimenClip = specimen.clip();
        if (specimenClip == originalClip) throw new AssertionError("Clip not defensive copy");
        if (!Arrays.equals(specimenClip, originalClip)) throw new AssertionError("Clip content mismatch");

        if (!Arrays.equals(specimen.parents(), first.parents)) throw new AssertionError("Parents mismatch");
        if (specimen.generation() != first.generation) throw new AssertionError("Generation mismatch");

        byte[] hash1 = specimen.hash();
        byte[] hash2 = specimen.hash();
        if (!Arrays.equals(hash1, hash2)) throw new AssertionError("Hash not consistent");

        SoundLineage.SoundSpecimen selected = SoundLineage.select(terrarium, first.id);
        if (!Arrays.equals(selected.clip(), first.clip)) throw new AssertionError("Select clip mismatch");

        SoundLineage.SoundSpecimen child = SoundLineage.breed(specimen, selected);
        if (child.clip().length > SoundLineage.MAX_FRAMES) throw new AssertionError("Child clip exceeds max frames");
        if (child.generation() != Math.max(specimen.generation(), selected.generation()) + 1) throw new AssertionError("Child generation wrong");
        if (child.parents().length == 0) throw new AssertionError("Child parents empty");

        SoundLineage.SoundSpecimen child2 = SoundLineage.breed(specimen, selected);
        if (!Arrays.equals(child.clip(), child2.clip())) throw new AssertionError("Breed not reproducible");
        if (!Arrays.equals(child.hash(), child2.hash())) throw new AssertionError("Breed hash not reproducible");

        float[] originalCopy = first.clip.clone();
        first.clip[0] = 999f;
        if (Arrays.equals(specimenClip, first.clip)) throw new AssertionError("Specimen not defensive after original modification");
        first.clip[0] = originalCopy[0];

        terrarium.reset();
        SoundTerrarium.Creature afterReset = terrarium.getInhabitants().get(0);
        SoundLineage.SoundSpecimen afterResetSpec = SoundLineage.capture(afterReset);
        if (afterResetSpec.generation() != 0) throw new AssertionError("After reset generation not 0");

        float[] childSamples = child.clip();
        for (float s : childSamples) {
            if (!Float.isFinite(s)) throw new AssertionError("Child sample not finite");
            if (s < -1.5f || s > 1.5f) throw new AssertionError("Child sample out of reasonable range: " + s);
        }

        System.out.println("SoundLineageTest passed");
    }
}
