package capabilities;

import java.nio.file.Path;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

public final class GenomeTone {
    public static final int RATE = NativeTones.RATE;
    public static final int MAX_GENOME = 1024 * 1024; // 1 MiB

    public record Recipe(byte[] genome, int startOffset, Map<String,Double> parameters) {
        public Recipe {
            if (genome == null || genome.length == 0)
                throw new IllegalArgumentException("Genome must not be null or empty");
            if (genome.length > MAX_GENOME)
                throw new IllegalArgumentException("Genome exceeds maximum size of " + MAX_GENOME + " bytes");
            if (startOffset != 0)
                throw new IllegalArgumentException("Only startOffset 0 is supported");
            if (parameters == null)
                throw new IllegalArgumentException("Parameters must not be null");
            for (Map.Entry<String,Double> e : parameters.entrySet()) {
                if (e.getValue() == null || !Double.isFinite(e.getValue()))
                    throw new IllegalArgumentException("Parameter " + e.getKey() + " must be finite");
            }
        }

        @Override
        public byte[] genome() {
            return genome.clone();
        }

        @Override
        public Map<String,Double> parameters() {
            return Map.copyOf(parameters);
        }
    }

    public record SynthesizedResult(Recipe recipe, NativeAudio.Clip clip) {}

    private GenomeTone() {}

    private static double mapRandom(double r, double lo, double hi) {
        return lo + r * (hi - lo);
    }

    public static SynthesizedResult synthesizeWithRecipe(byte[] genome) {
        if (genome == null || genome.length == 0)
            throw new IllegalArgumentException("Genome must not be null or empty");
        if (genome.length > MAX_GENOME)
            throw new IllegalArgumentException("Genome exceeds maximum size of " + MAX_GENOME + " bytes");

        NativeKeflex keflex = new NativeKeflex();
        keflex.install(genome, "genome", 0); // start at offset 0

        double freq1 = mapRandom(keflex.random(), 20.0, 12000.0);
        double freq2 = mapRandom(keflex.random(), 20.0, 12000.0);
        double pan = keflex.random();
        double amp = keflex.random();
        double dur = mapRandom(keflex.random(), 0.05, 5.0);

        NativeAudio.Clip clip;
        try (NativeTones.Oscillator osc = new NativeTones.Oscillator()) {
            osc.render(freq1, freq2, pan, amp, dur, false);
            clip = osc.rendered();
        } catch (Exception e) {
            throw new RuntimeException("Synthesis failed", e);
        }

        Map<String,Double> params = new LinkedHashMap<>();
        params.put("frequency1", freq1);
        params.put("frequency2", freq2);
        params.put("pan", pan);
        params.put("amplitude", amp);
        params.put("duration", dur);

        Recipe recipe = new Recipe(genome, 0, params);
        return new SynthesizedResult(recipe, clip);
    }

    public static NativeAudio.Clip synthesize(byte[] genome) {
        return synthesizeWithRecipe(genome).clip();
    }

    public static NativeAudio.Clip fromPath(Path path) throws IOException {
        return synthesize(NativeKeflex.readGenome(path));
    }
}