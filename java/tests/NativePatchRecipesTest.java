package tests;

import capabilities.*;
import shared.Json;

import java.util.*;

/**
 * Standalone test fixture for {@link NativePatchRecipes}.
 * Tests three local recipes, serialization round-trip, unknown operation rejection,
 * version check, and strict bounds.
 */
public final class NativePatchRecipesTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        testRecipeDefinitionsExist();
        testPassageGenomeToneRecipe();
        testGenomeSignalRecipe();
        testAudioObservationsRecipe();
        testSerializationRoundTrip();
        testUnknownOperationRejected();
        testUnsupportedVersionRejected();
        testNameBounds();
        testInputBounds();
        testOutputBounds();
        testConfigBounds();

        System.out.println("\n=== Results ===");
        System.out.println("Passed: " + passed);
        System.out.println("Failed: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testRecipeDefinitionsExist() {
        // Verify that the three expected operations are in the registry
        check(NativePatchRecipes.REGISTRY.containsKey("passage_to_genome"),
                "registry contains passage_to_genome");
        check(NativePatchRecipes.REGISTRY.containsKey("genome_to_tone"),
                "registry contains genome_to_tone");
        check(NativePatchRecipes.REGISTRY.containsKey("genome_to_signal"),
                "registry contains genome_to_signal");
        check(NativePatchRecipes.REGISTRY.containsKey("audio_to_observations"),
                "registry contains audio_to_observations");
        check(NativePatchRecipes.REGISTRY.size() == 4,
                "registry size == 4");
    }

    private static void testPassageGenomeToneRecipe() {
        // passage -> genome -> tone
        // PassageMaterial is created via its public static factory method.
        PassageMaterial passage = PassageMaterial.of("Hello world test passage");
        byte[] genome = (byte[]) NativeOperation.PASSAGE_TO_GENOME.execute(
                Map.of("passage", passage), Map.of()).value();
        check(genome != null && genome.length > 0, "passage_to_genome produced non-empty genome");

        NativeOperation.Result toneResult = NativeOperation.GENOME_TO_TONE.execute(
                Map.of("genome", genome), Map.of());
        check(toneResult.isSuccess(), "genome_to_tone succeeded");
        check(toneResult.value() instanceof GenomeTone.SynthesizedResult,
                "genome_to_tone output is SynthesizedResult");
        GenomeTone.SynthesizedResult synth = (GenomeTone.SynthesizedResult) toneResult.value();
        check(synth.clip().frames() > 0, "synthesized clip has frames");
        check(synth.recipe().genome().length == genome.length,
                "recipe genome length matches input");
    }

    private static void testGenomeSignalRecipe() {
        // genome -> signal
        byte[] genome = {0x00, 0x7F, (byte)0xFF, 0x01, 0x50};
        NativeOperation.Result result = NativePatchRecipes.GENOME_TO_SIGNAL.execute(
                Map.of("genome", genome), Map.of());
        check(result.isSuccess(), "genome_to_signal succeeded");
        check(result.value() instanceof double[], "genome_to_signal output is double[]");
        double[] signal = (double[]) result.value();
        check(signal.length == genome.length, "signal length matches genome length");
        // Verify mapping: (unsigned / 127.5) - 1.0, clamped to [-1,1]
        for (int i = 0; i < genome.length; i++) {
            int unsigned = genome[i] & 0xFF;
            double expected = (unsigned / 127.5) - 1.0;
            if (expected < -1.0) expected = -1.0;
            if (expected > 1.0) expected = 1.0;
            check(Math.abs(signal[i] - expected) < 0.0001,
                    "signal[" + i + "] matches expected " + expected);
        }
    }

    private static void testAudioObservationsRecipe() {
        // Generate an audio clip via GenomeTone.synthesize (uses NativeTones)
        byte[] genome = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08};
        NativeAudio.Clip clip = GenomeTone.synthesize(genome);
        check(clip.frames() > 0, "audio clip has frames");

        NativeOperation.Result result = NativePatchRecipes.AUDIO_TO_OBSERVATIONS.execute(
                Map.of("audio", clip), Map.of());
        check(result.isSuccess(), "audio_to_observations succeeded");
        check(result.value() instanceof Map, "audio_to_observations output is a Map");
        @SuppressWarnings("unchecked")
        Map<String, Object> output = (Map<String, Object>) result.value();
        check(output.containsKey("features") && output.containsKey("controls"),
                "output contains features and controls");
        String featuresJson = (String) output.get("features");
        String controlsJson = (String) output.get("controls");
        check(featuresJson != null && featuresJson.contains("rms"),
                "features JSON is valid");
        check(controlsJson != null && controlsJson.contains("frequency"),
                "controls JSON is valid");
    }

    private static void testSerializationRoundTrip() {
        // Build a recipe definition, serialize, deserialize, compare
        NativePatchRecipes.RecipeDefinition original = new NativePatchRecipes.RecipeDefinition(
                NativePatchRecipes.CURRENT_VERSION,
                "test_recipe",
                "genome_to_signal",
                Map.of("genome", new byte[]{0x01}),
                List.of("signal"),
                Map.of()
        );
        String json = NativePatchRecipes.serializeRecipe(original);
        check(json != null && !json.isEmpty(), "serialized JSON not empty");

        NativePatchRecipes.RecipeDefinition restored = NativePatchRecipes.deserializeRecipe(json);
        check(restored.version() == original.version(), "version matches");
        check(restored.name().equals(original.name()), "name matches");
        check(restored.operationName().equals(original.operationName()), "operationName matches");
        check(restored.inputs().equals(original.inputs()), "inputs match");
        check(restored.outputs().equals(original.outputs()), "outputs match");
        check(restored.config().equals(original.config()), "config matches");
    }

    private static void testUnknownOperationRejected() {
        try {
            new NativePatchRecipes.RecipeDefinition(
                    NativePatchRecipes.CURRENT_VERSION,
                    "bad_op",
                    "nonexistent_op",
                    Map.of(),
                    List.of(),
                    Map.of()
            );
            fail("Expected IllegalArgumentException for unknown operation");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    private static void testUnsupportedVersionRejected() {
        // Create JSON with version 0 (unsupported)
        String json = "{\"version\":0,\"name\":\"v0\",\"operationName\":\"genome_to_signal\",\"inputs\":{},\"outputs\":[],\"config\":{}}";
        try {
            NativePatchRecipes.deserializeRecipe(json);
            fail("Expected IllegalArgumentException for unsupported version");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    private static void testNameBounds() {
        // Name too long
        String longName = "a".repeat(NativePatchRecipes.MAX_NAME_LENGTH + 1);
        try {
            new NativePatchRecipes.RecipeDefinition(
                    NativePatchRecipes.CURRENT_VERSION,
                    longName,
                    "genome_to_signal",
                    Map.of(),
                    List.of(),
                    Map.of()
            );
            fail("Expected IllegalArgumentException for name too long");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    private static void testInputBounds() {
        Map<String, Object> manyInputs = new LinkedHashMap<>();
        for (int i = 0; i < NativePatchRecipes.MAX_INPUTS + 1; i++) {
            manyInputs.put("k" + i, "v");
        }
        try {
            new NativePatchRecipes.RecipeDefinition(
                    NativePatchRecipes.CURRENT_VERSION,
                    "too_many_inputs",
                    "genome_to_signal",
                    manyInputs,
                    List.of(),
                    Map.of()
            );
            fail("Expected IllegalArgumentException for too many inputs");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    private static void testOutputBounds() {
        List<String> manyOutputs = new ArrayList<>();
        for (int i = 0; i < NativePatchRecipes.MAX_OUTPUTS + 1; i++) {
            manyOutputs.add("o" + i);
        }
        try {
            new NativePatchRecipes.RecipeDefinition(
                    NativePatchRecipes.CURRENT_VERSION,
                    "too_many_outputs",
                    "genome_to_signal",
                    Map.of(),
                    manyOutputs,
                    Map.of()
            );
            fail("Expected IllegalArgumentException for too many outputs");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    private static void testConfigBounds() {
        Map<String, Object> manyConfig = new LinkedHashMap<>();
        for (int i = 0; i < NativePatchRecipes.MAX_CONFIG_ENTRIES + 1; i++) {
            manyConfig.put("c" + i, i);
        }
        try {
            new NativePatchRecipes.RecipeDefinition(
                    NativePatchRecipes.CURRENT_VERSION,
                    "too_many_config",
                    "genome_to_signal",
                    Map.of(),
                    List.of(),
                    manyConfig
            );
            fail("Expected IllegalArgumentException for too many config entries");
        } catch (IllegalArgumentException e) {
            pass();
        }
    }

    // ---- helpers ----

    private static void check(boolean condition, String message) {
        if (!condition) {
            fail(message);
        } else {
            pass();
        }
    }

    private static void pass() {
        passed++;
    }

    private static void fail(String message) {
        failed++;
        System.err.println("FAIL: " + message);
    }
}