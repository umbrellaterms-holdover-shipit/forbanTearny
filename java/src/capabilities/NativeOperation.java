package capabilities;

import java.util.*;

/**
 * Typed operation descriptors and value contracts for the patch graph.
 * Defines finite known value kinds, named input/output ports, bounds,
 * explicit failure, immutable recipe and provenance.
 *
 * <p>Real adapters:
 * <ul>
 *   <li>{@link #PASSAGE_TO_GENOME} – converts {@link PassageMaterial} to genome bytes</li>
 *   <li>{@link #GENOME_TO_TONE} – converts genome bytes to {@link GenomeTone.SynthesizedResult}</li>
 * </ul>
 */
public final class NativeOperation {

    /** Finite known value kinds. */
    public enum ValueKind {
        TEXT,
        PASSAGE,
        GENOME,
        AUDIO,
        SIGNAL,
        TONE
    }

    /** Named input/output port with kind and required flag. */
    public record Port(String name, ValueKind kind, boolean required, String description) {}

    /** Operation descriptor with name, description, input and output ports. */
    public record Descriptor(String name, String description, List<Port> inputs, List<Port> outputs) {}

    /** Immutable result: success flag, value, and optional failure reason. */
    public record Result(boolean success, Object value, String failureReason) {
        public boolean isSuccess() { return success; }
        public boolean isFailure() { return !success; }
        public Object value() { return value; }
        public String failureReason() { return failureReason; }
    }

    /** Abstract base for a native operation with a descriptor. */
    public static abstract class Operation {
        private final Descriptor descriptor;

        protected Operation(Descriptor descriptor) {
            this.descriptor = descriptor;
        }

        public Descriptor descriptor() {
            return descriptor;
        }

        /** Execute this operation with the given inputs and configuration. */
        public abstract Result execute(Map<String, Object> inputs, Map<String, Object> config);
    }

    // -- Adapters -------------------------------------------------------------

    /** Converts a {@link PassageMaterial} to genome bytes. */
    public static final Operation PASSAGE_TO_GENOME = new Operation(
        new Descriptor("passage_to_genome", "Convert passage text to genome bytes",
            List.of(new Port("passage", ValueKind.PASSAGE, true, "Input passage material")),
            List.of(new Port("genome", ValueKind.GENOME, true, "Output genome bytes"))
        )
    ) {
        @Override
        public Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            Object passageObj = inputs.get("passage");
            if (passageObj == null) {
                return new Result(false, null, "Missing required input: passage");
            }
            if (!(passageObj instanceof PassageMaterial)) {
                return new Result(false, null, "Input 'passage' must be PassageMaterial");
            }
            PassageMaterial passage = (PassageMaterial) passageObj;
            byte[] genome = passage.materialBytes();
            if (genome == null || genome.length == 0) {
                return new Result(false, null, "Passage material is empty");
            }
            return new Result(true, genome, null);
        }
    };

    /** Converts genome bytes to a synthesized tone via {@link GenomeTone}. */
    public static final Operation GENOME_TO_TONE = new Operation(
        new Descriptor("genome_to_tone", "Convert genome bytes to synthesized tone",
            List.of(new Port("genome", ValueKind.GENOME, true, "Input genome bytes")),
            List.of(
                new Port("tone", ValueKind.TONE, true, "Synthesized tone result"),
                new Port("recipe", ValueKind.TEXT, true, "Recipe parameters")
            )
        )
    ) {
        @Override
        public Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            Object genomeObj = inputs.get("genome");
            if (genomeObj == null) {
                return new Result(false, null, "Missing required input: genome");
            }
            if (!(genomeObj instanceof byte[])) {
                return new Result(false, null, "Input 'genome' must be byte[]");
            }
            byte[] genome = (byte[]) genomeObj;
            if (genome.length == 0) {
                return new Result(false, null, "Genome is empty");
            }
            try {
                GenomeTone.SynthesizedResult synth = GenomeTone.synthesizeWithRecipe(genome);
                return new Result(true, synth, null);
            } catch (Exception e) {
                return new Result(false, null, "Synthesis failed: " + e.getMessage());
            }
        }
    };

    private NativeOperation() {}
}
