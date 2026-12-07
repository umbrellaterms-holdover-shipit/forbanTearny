package capabilities;

import shared.Json;

import java.util.*;

/**
 * Built-in patch recipes with versioned local serialization, fixed registry and strict bounds.
 * <p>
 * Provides three runnable local recipes:
 * <ul>
 *   <li>passage_to_genome – converts {@link PassageMaterial} to genome bytes</li>
 *   <li>genome_to_tone – converts genome bytes to synthesized tone</li>
 *   <li>genome_to_signal – converts genome bytes to a signal (double array)</li>
 *   <li>audio_to_observations – converts an audio clip to observed features and controls</li>
 * </ul>
 * The registry of known operation descriptors is fixed and used for validation during deserialization.
 * Serialization uses the existing {@link shared.Json} codec with a version field.
 * Strict bounds are enforced on recipe name length, config size, and input/output counts.
 */
public final class NativePatchRecipes {

    /** Current serialization version. */
    public static final int CURRENT_VERSION = 1;

    /** Maximum length of a recipe name. */
    public static final int MAX_NAME_LENGTH = 128;

    /** Maximum number of config entries. */
    public static final int MAX_CONFIG_ENTRIES = 20;

    /** Maximum number of inputs per recipe. */
    public static final int MAX_INPUTS = 10;

    /** Maximum number of outputs per recipe. */
    public static final int MAX_OUTPUTS = 10;

    // -----------------------------------------------------------------------
    // Additional local operations (must be defined before REGISTRY)
    // -----------------------------------------------------------------------

    /** Converts genome bytes to a signal (double array). */
    public static final NativeOperation.Operation GENOME_TO_SIGNAL = new NativeOperation.Operation(
        new NativeOperation.Descriptor("genome_to_signal", "Convert genome bytes to a signal (double array)",
            List.of(new NativeOperation.Port("genome", NativeOperation.ValueKind.GENOME, true, "Input genome bytes")),
            List.of(new NativeOperation.Port("signal", NativeOperation.ValueKind.SIGNAL, true, "Output signal as double array"))
        )
    ) {
        @Override
        public NativeOperation.Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            Object genomeObj = inputs.get("genome");
            if (genomeObj == null) {
                return new NativeOperation.Result(false, null, "Missing required input: genome");
            }
            if (!(genomeObj instanceof byte[] genome)) {
                return new NativeOperation.Result(false, null, "Input 'genome' must be byte[]");
            }
            double[] signal = new double[genome.length];
            for (int i = 0; i < genome.length; i++) {
                int unsigned = genome[i] & 0xFF;
                double value = (unsigned / 127.5) - 1.0;
                // Clamp to [-1, 1]
                if (value < -1.0) value = -1.0;
                if (value > 1.0) value = 1.0;
                signal[i] = value;
            }
            return new NativeOperation.Result(true, signal, null);
        }
    };

    /** Converts an audio clip to observed features and controls. */
    public static final NativeOperation.Operation AUDIO_TO_OBSERVATIONS = new NativeOperation.Operation(
        new NativeOperation.Descriptor("audio_to_observations", "Extract features and controls from an audio clip",
            List.of(new NativeOperation.Port("audio", NativeOperation.ValueKind.AUDIO, true, "Input audio clip")),
            List.of(
                new NativeOperation.Port("features", NativeOperation.ValueKind.TEXT, true, "JSON string of features"),
                new NativeOperation.Port("controls", NativeOperation.ValueKind.TEXT, true, "JSON string of controls")
            )
        )
    ) {
        @Override
        public NativeOperation.Result execute(Map<String, Object> inputs, Map<String, Object> config) {
            Object audioObj = inputs.get("audio");
            if (audioObj == null) {
                return new NativeOperation.Result(false, null, "Missing required input: audio");
            }
            if (!(audioObj instanceof NativeAudio.Clip clip)) {
                return new NativeOperation.Result(false, null, "Input 'audio' must be NativeAudio.Clip");
            }
            // Use AcousticObservation to extract features and controls
            AcousticObservation.Observation obs = AcousticObservation.observe(clip);
            String featuresJson = Json.write(obs.features());
            String controlsJson = Json.write(obs.controls());
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("features", featuresJson);
            output.put("controls", controlsJson);
            return new NativeOperation.Result(true, output, null);
        }
    };

    // -----------------------------------------------------------------------
    // Registry of known operations (used for validation during deserialization)
    // -----------------------------------------------------------------------

    /** Fixed registry of all known operation descriptors. */
    public static final Map<String, NativeOperation.Operation> REGISTRY = Map.of(
        "passage_to_genome", NativeOperation.PASSAGE_TO_GENOME,
        "genome_to_tone", NativeOperation.GENOME_TO_TONE,
        "genome_to_signal", GENOME_TO_SIGNAL,
        "audio_to_observations", AUDIO_TO_OBSERVATIONS
    );

    // -----------------------------------------------------------------------
    // Recipe definition record with validation
    // -----------------------------------------------------------------------

    /**
     * Immutable recipe definition with strict bounds and operation validation.
     *
     * @param version       serialization version (must equal {@link #CURRENT_VERSION})
     * @param name          recipe name (max {@link #MAX_NAME_LENGTH} characters)
     * @param operationName name of the operation (must be in {@link #REGISTRY})
     * @param inputs        input bindings (max {@link #MAX_INPUTS} entries)
     * @param outputs       output port names (max {@link #MAX_OUTPUTS} entries)
     * @param config        configuration map (max {@link #MAX_CONFIG_ENTRIES} entries)
     * @throws IllegalArgumentException if any bound is exceeded or operation is unknown
     */
    public record RecipeDefinition(
        int version,
        String name,
        String operationName,
        Map<String, Object> inputs,
        List<String> outputs,
        Map<String, Object> config
    ) {
        public RecipeDefinition {
            // Version check
            if (version != CURRENT_VERSION) {
                throw new IllegalArgumentException("Unsupported version: " + version + " (expected " + CURRENT_VERSION + ")");
            }
            // Name bounds
            if (name == null || name.isEmpty()) {
                throw new IllegalArgumentException("Recipe name must not be null or empty");
            }
            if (name.length() > MAX_NAME_LENGTH) {
                throw new IllegalArgumentException("Recipe name too long: " + name.length() + " > " + MAX_NAME_LENGTH);
            }
            // Operation validation
            if (operationName == null || !REGISTRY.containsKey(operationName)) {
                throw new IllegalArgumentException("Unknown operation: " + operationName);
            }
            // Input bounds
            if (inputs == null) {
                inputs = Map.of();
            }
            if (inputs.size() > MAX_INPUTS) {
                throw new IllegalArgumentException("Too many inputs: " + inputs.size() + " > " + MAX_INPUTS);
            }
            // Output bounds
            if (outputs == null) {
                outputs = List.of();
            }
            if (outputs.size() > MAX_OUTPUTS) {
                throw new IllegalArgumentException("Too many outputs: " + outputs.size() + " > " + MAX_OUTPUTS);
            }
            // Config bounds
            if (config == null) {
                config = Map.of();
            }
            if (config.size() > MAX_CONFIG_ENTRIES) {
                throw new IllegalArgumentException("Too many config entries: " + config.size() + " > " + MAX_CONFIG_ENTRIES);
            }
            // Defensive copies
            inputs = Map.copyOf(inputs);
            outputs = List.copyOf(outputs);
            config = Map.copyOf(config);
        }
    }

    // -----------------------------------------------------------------------
    // Serialization
    // -----------------------------------------------------------------------

    /**
     * Serialize a recipe definition to a JSON string.
     *
     * @param recipe the recipe definition
     * @return JSON string
     */
    public static String serializeRecipe(RecipeDefinition recipe) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", recipe.version());
        map.put("name", recipe.name());
        map.put("operationName", recipe.operationName());
        map.put("inputs", new LinkedHashMap<>(recipe.inputs()));
        map.put("outputs", new ArrayList<>(recipe.outputs()));
        map.put("config", new LinkedHashMap<>(recipe.config()));
        return Json.write(map);
    }

    /**
     * Deserialize a recipe definition from a JSON string.
     * <p>
     * Rejects unknown operations (not in registry) and unsupported versions.
     *
     * @param json the JSON string
     * @return the recipe definition
     * @throws IllegalArgumentException if the JSON is malformed, version unsupported, or operation unknown
     */
    @SuppressWarnings("unchecked")
    public static RecipeDefinition deserializeRecipe(String json) {
        Object parsed = Json.read(json);
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected a JSON object");
        }
        // Version
        Object versionObj = map.get("version");
        if (!(versionObj instanceof Number versionNum)) {
            throw new IllegalArgumentException("Missing or non-numeric 'version'");
        }
        int version = versionNum.intValue();
        if (version != CURRENT_VERSION) {
            throw new IllegalArgumentException("Unsupported version: " + version + " (expected " + CURRENT_VERSION + ")");
        }
        // Name
        Object nameObj = map.get("name");
        if (!(nameObj instanceof String name)) {
            throw new IllegalArgumentException("Missing or non-string 'name'");
        }
        // Operation name
        Object opNameObj = map.get("operationName");
        if (!(opNameObj instanceof String operationName)) {
            throw new IllegalArgumentException("Missing or non-string 'operationName'");
        }
        if (!REGISTRY.containsKey(operationName)) {
            throw new IllegalArgumentException("Unknown operation: " + operationName);
        }
        // Inputs
        Map<String, Object> inputs = new LinkedHashMap<>();
        Object inputsObj = map.get("inputs");
        if (inputsObj instanceof Map<?, ?> inputsMap) {
            for (Map.Entry<?, ?> e : inputsMap.entrySet()) {
                if (!(e.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("Input keys must be strings");
                }
                inputs.put(key, e.getValue());
            }
        } else if (inputsObj != null) {
            throw new IllegalArgumentException("'inputs' must be a JSON object");
        }
        // Outputs
        List<String> outputs = new ArrayList<>();
        Object outputsObj = map.get("outputs");
        if (outputsObj instanceof List<?> outputsList) {
            for (Object item : outputsList) {
                if (!(item instanceof String)) {
                    throw new IllegalArgumentException("Output items must be strings");
                }
                outputs.add((String) item);
            }
        } else if (outputsObj != null) {
            throw new IllegalArgumentException("'outputs' must be a JSON array");
        }
        // Config
        Map<String, Object> config = new LinkedHashMap<>();
        Object configObj = map.get("config");
        if (configObj instanceof Map<?, ?> configMap) {
            for (Map.Entry<?, ?> e : configMap.entrySet()) {
                if (!(e.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("Config keys must be strings");
                }
                config.put(key, e.getValue());
            }
        } else if (configObj != null) {
            throw new IllegalArgumentException("'config' must be a JSON object");
        }
        // Construct and return (validation happens in record constructor)
        return new RecipeDefinition(version, name, operationName, inputs, outputs, config);
    }
}