package capabilities;

import java.nio.file.Path;

public final class GenomeToneTest {
    public static void main(String[] args) throws Exception {
        testExactReplay();
        testEmptyGenome();
        testOversizedInput();
        testFromPath();
        System.out.println("All GenomeTone tests passed.");
    }

    static void testExactReplay() {
        byte[] genome = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        GenomeTone.SynthesizedResult r1 = GenomeTone.synthesizeWithRecipe(genome);
        GenomeTone.SynthesizedResult r2 = GenomeTone.synthesizeWithRecipe(genome);
        NativeAudio.Clip c1 = r1.clip();
        NativeAudio.Clip c2 = r2.clip();
        float[] s1 = c1.samples();
        float[] s2 = c2.samples();
        if (s1.length != s2.length) throw new AssertionError("Length mismatch: " + s1.length + " vs " + s2.length);
        for (int i = 0; i < s1.length; i++) {
            if (s1[i] != s2[i]) throw new AssertionError("Sample mismatch at " + i + ": " + s1[i] + " vs " + s2[i]);
        }
        // Verify recipe matches
        GenomeTone.Recipe rec1 = r1.recipe();
        GenomeTone.Recipe rec2 = r2.recipe();
        if (!rec1.parameters().equals(rec2.parameters())) throw new AssertionError("Recipe parameters differ");
        if (rec1.startOffset() != rec2.startOffset()) throw new AssertionError("Recipe offsets differ");
        System.out.println("testExactReplay passed");
    }

    static void testEmptyGenome() {
        try {
            GenomeTone.synthesizeWithRecipe(new byte[0]);
            throw new AssertionError("Expected exception for empty genome");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            GenomeTone.synthesize(null);
            throw new AssertionError("Expected exception for null genome");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("testEmptyGenome passed");
    }

    static void testOversizedInput() {
        try {
            byte[] big = new byte[GenomeTone.MAX_GENOME + 1];
            GenomeTone.synthesizeWithRecipe(big);
            throw new AssertionError("Expected exception for oversized genome");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("testOversizedInput passed");
    }

    static void testFromPath() throws Exception {
        // Create a temporary genome file
        byte[] genome = new byte[]{10, 20, 30, 40, 50};
        Path tmp = java.nio.file.Files.createTempFile("genome", ".bin");
        try {
            java.nio.file.Files.write(tmp, genome);
            NativeAudio.Clip clip = GenomeTone.fromPath(tmp);
            if (clip.frames() == 0) throw new AssertionError("Clip should have frames");
            System.out.println("testFromPath passed");
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
    }
}