package capabilities;

import java.nio.file.Path;
import java.util.Map;

public final class GenomeToneTest {
    public static void main(String[] args) throws Exception {
        testExactReplay();
        testEmptyGenome();
        testOversizedInput();
        testFromPath();
        testRecipeImmutability();
        testAccessorDefensiveCopy();
        testParameterImmutability();
        testFiniteParameters();
        testRecipeGenomeBounded();
        testStartOffsetMustBeZero();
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

    static void testRecipeImmutability() {
        byte[] orig = new byte[]{1, 2, 3, 4, 5};
        Map<String,Double> params = new java.util.LinkedHashMap<>();
        params.put("a", 1.0);
        GenomeTone.Recipe rec = new GenomeTone.Recipe(orig, 0, params);
        // Mutate input after construction
        orig[0] = 99;
        params.put("a", 999.0);
        // Verify recipe is unchanged
        if (rec.genome()[0] != 1) throw new AssertionError("Recipe genome mutated by input");
        if (rec.parameters().get("a") != 1.0) throw new AssertionError("Recipe parameters mutated by input");
        System.out.println("testRecipeImmutability passed");
    }

    static void testAccessorDefensiveCopy() {
        byte[] orig = new byte[]{10, 20, 30};
        Map<String,Double> params = new java.util.LinkedHashMap<>();
        params.put("x", 2.5);
        GenomeTone.Recipe rec = new GenomeTone.Recipe(orig, 0, params);
        byte[] gotGenome = rec.genome();
        Map<String,Double> gotParams = rec.parameters();
        // Mutate the returned values
        gotGenome[0] = 99;
        gotParams.put("x", 999.0);
        // Re-fetch and verify original is intact
        if (rec.genome()[0] != 10) throw new AssertionError("Accessor returned mutable genome");
        if (rec.parameters().get("x") != 2.5) throw new AssertionError("Accessor returned mutable parameters");
        System.out.println("testAccessorDefensiveCopy passed");
    }

    static void testParameterImmutability() {
        Map<String,Double> params = new java.util.LinkedHashMap<>();
        params.put("a", 1.0);
        params.put("b", 2.0);
        GenomeTone.Recipe rec = new GenomeTone.Recipe(new byte[]{1,2}, 0, params);
        // Try to modify the returned map
        try {
            rec.parameters().put("c", 3.0);
            // If it doesn't throw, that's okay as long as it doesn't affect the recipe
        } catch (UnsupportedOperationException e) {
            // Expected for unmodifiable map
        }
        if (rec.parameters().size() != 2) throw new AssertionError("Parameter map was mutable");
        System.out.println("testParameterImmutability passed");
    }

    static void testFiniteParameters() {
        Map<String,Double> params = new java.util.LinkedHashMap<>();
        params.put("nan", Double.NaN);
        try {
            new GenomeTone.Recipe(new byte[]{1}, 0, params);
            throw new AssertionError("Expected exception for NaN parameter");
        } catch (IllegalArgumentException e) {
            // expected
        }
        params.clear();
        params.put("inf", Double.POSITIVE_INFINITY);
        try {
            new GenomeTone.Recipe(new byte[]{1}, 0, params);
            throw new AssertionError("Expected exception for infinite parameter");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("testFiniteParameters passed");
    }

    static void testRecipeGenomeBounded() {
        try {
            byte[] big = new byte[GenomeTone.MAX_GENOME + 1];
            new GenomeTone.Recipe(big, 0, Map.of("a", 1.0));
            throw new AssertionError("Expected exception for oversized recipe genome");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("testRecipeGenomeBounded passed");
    }

    static void testStartOffsetMustBeZero() {
        try {
            new GenomeTone.Recipe(new byte[]{1,2,3}, 1, Map.of("a", 1.0));
            throw new AssertionError("Expected exception for non-zero startOffset");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            new GenomeTone.Recipe(new byte[]{1,2,3}, -1, Map.of("a", 1.0));
            throw new AssertionError("Expected exception for negative startOffset");
        } catch (IllegalArgumentException e) {
            // expected
        }
        // Zero should work
        new GenomeTone.Recipe(new byte[]{1,2,3}, 0, Map.of("a", 1.0));
        System.out.println("testStartOffsetMustBeZero passed");
    }
}