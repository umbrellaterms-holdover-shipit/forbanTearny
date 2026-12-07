package capabilities;

import java.util.*;

/**
 * Standalone test fixture for NativeOperation adapters.
 * Runs passage->genome and genome->tone adapters with explicit checks.
 */
public final class NativeOperationTest {

    public static void main(String[] args) {
        testPassageToGenome();
        testGenomeToTone();
        testFailureCases();
        testDescriptor();
        System.out.println("All NativeOperation tests passed.");
    }

    // -- Passage -> Genome ----------------------------------------------------

    private static void testPassageToGenome() {
        // Create a passage with some text
        PassageMaterial passage = PassageMaterial.of("ACGTACGT", "test-source");
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("passage", passage);

        NativeOperation.Result result = NativeOperation.PASSAGE_TO_GENOME.execute(inputs, Map.of());
        if (!result.isSuccess()) {
            throw new AssertionError("PASSAGE_TO_GENOME should succeed: " + result.failureReason());
        }

        byte[] genome = (byte[]) result.value();
        if (genome == null || genome.length == 0) {
            throw new AssertionError("Genome should not be null or empty");
        }

        // Verify genome can be used by GenomeTone
        GenomeTone.SynthesizedResult synth = GenomeTone.synthesizeWithRecipe(genome);
        if (synth == null || synth.clip() == null) {
            throw new AssertionError("Synthesized result should have a clip");
        }
        if (synth.clip().frames() <= 0) {
            throw new AssertionError("Synthesized clip should have frames");
        }

        System.out.println("PASSAGE_TO_GENOME: passage '" + passage.originalText() + "' -> "
            + genome.length + " bytes -> " + synth.clip().frames() + " audio frames");
    }

    // -- Genome -> Tone -------------------------------------------------------

    private static void testGenomeToTone() {
        // Use a known genome sequence
        byte[] genome = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08};
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("genome", genome);

        NativeOperation.Result result = NativeOperation.GENOME_TO_TONE.execute(inputs, Map.of());
        if (!result.isSuccess()) {
            throw new AssertionError("GENOME_TO_TONE should succeed: " + result.failureReason());
        }

        GenomeTone.SynthesizedResult synth = (GenomeTone.SynthesizedResult) result.value();
        if (synth == null) {
            throw new AssertionError("Result should be a SynthesizedResult");
        }
        if (synth.clip() == null || synth.clip().frames() <= 0) {
            throw new AssertionError("Synthesized clip should have frames");
        }
        if (synth.recipe() == null) {
            throw new AssertionError("Synthesized result should have a recipe");
        }

        // Verify recipe parameters are present
        Map<String, Double> params = synth.recipe().parameters();
        if (params == null || !params.containsKey("frequency1")) {
            throw new AssertionError("Recipe should contain frequency1 parameter");
        }

        System.out.println("GENOME_TO_TONE: " + genome.length + " bytes -> "
            + synth.clip().frames() + " audio frames, freq1=" + params.get("frequency1"));
    }

    // -- Failure cases --------------------------------------------------------

    private static void testFailureCases() {
        // Missing input
        NativeOperation.Result result = NativeOperation.PASSAGE_TO_GENOME.execute(Map.of(), Map.of());
        if (!result.isFailure()) {
            throw new AssertionError("Missing input should fail");
        }
        System.out.println("PASSAGE_TO_GENOME missing input: " + result.failureReason());

        // Wrong input type
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("passage", "not a passage");
        result = NativeOperation.PASSAGE_TO_GENOME.execute(inputs, Map.of());
        if (!result.isFailure()) {
            throw new AssertionError("Wrong input type should fail");
        }
        System.out.println("PASSAGE_TO_GENOME wrong type: " + result.failureReason());

        // Empty genome for genome->tone
        inputs = new LinkedHashMap<>();
        inputs.put("genome", new byte[0]);
        result = NativeOperation.GENOME_TO_TONE.execute(inputs, Map.of());
        if (!result.isFailure()) {
            throw new AssertionError("Empty genome should fail");
        }
        System.out.println("GENOME_TO_TONE empty genome: " + result.failureReason());
    }

    // -- Descriptor checks ----------------------------------------------------

    private static void testDescriptor() {
        NativeOperation.Descriptor desc = NativeOperation.PASSAGE_TO_GENOME.descriptor();
        if (desc == null) {
            throw new AssertionError("PASSAGE_TO_GENOME should have a descriptor");
        }
        if (!"passage_to_genome".equals(desc.name())) {
            throw new AssertionError("Unexpected descriptor name: " + desc.name());
        }
        if (desc.inputs().size() != 1) {
            throw new AssertionError("Expected 1 input port, got " + desc.inputs().size());
        }
        if (desc.outputs().size() != 1) {
            throw new AssertionError("Expected 1 output port, got " + desc.outputs().size());
        }
        NativeOperation.Port inputPort = desc.inputs().get(0);
        if (inputPort.kind() != NativeOperation.ValueKind.PASSAGE) {
            throw new AssertionError("Expected PASSAGE kind, got " + inputPort.kind());
        }
        if (!inputPort.required()) {
            throw new AssertionError("Input port should be required");
        }

        desc = NativeOperation.GENOME_TO_TONE.descriptor();
        if (desc == null) {
            throw new AssertionError("GENOME_TO_TONE should have a descriptor");
        }
        if (desc.outputs().size() != 2) {
            throw new AssertionError("Expected 2 output ports, got " + desc.outputs().size());
        }

        System.out.println("Descriptor checks passed.");
    }
}
