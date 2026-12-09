package builder;

import java.util.*;

/** Explicit, bounded experiment descriptors; no arbitrary reflection or implicit side effects. */
public final class ExperimentCatalog {
    private ExperimentCatalog(){}
    public record Field(String name,String initial,String meaning){}
    public record Recipe(String id,String name,String symbol,String description,boolean stateful,List<Field> fields){
        public Recipe{fields=List.copyOf(fields);}
        public String toString(){return name;}
    }
    private static Field field(String name,String initial,String meaning){return new Field(name,initial,meaning);}
    public static final List<Recipe> RECIPES=List.of(
        new Recipe("keflex","Keflex · ingest and draw","NativeKeflex.ingest / draw","Ingest text into a real built-in genome, then draw values. Subsequent calls retain the modified genome and bit cursor.",true,List.of(field("Text","water","UTF-8 text, at most 1024 characters"),field("Count","16","1–64 draws"))),
        new Recipe("keflex_draw","Keflex · draw only","NativeKeflex.draw","Draw successive values from the same genome; no ingestion. Reset returns to initial cursor.",true,List.of(field("Count","16","1–64 draws"))),
        new Recipe("tone","Audio · oscillator block","NativeTones.mix","Render a stereo PCM block without opening any audio device; retains oscillator phase.",true,List.of(field("Frequency","220","20–12000 Hz"),field("Pan","0.5","0–1"),field("Amplitude","0.7","0–1"),field("Frames","1024","64–4096 frames"))),
        new Recipe("pitch","Audio · pitch measurement","NativeSignal.pitch","Estimate pitch of the native synthesized test tone. Shows confidence and detected frequency, or null.",false,List.of(field("Frequency","220","65–1500 Hz"),field("Frames","4096","256–4096 samples"))),
        new Recipe("convolve","Math · convolution","NativeFft.convolve","Linear convolution of two small real arrays via the shared FFT.",false,List.of(field("A","1, 2, 3","1–64 comma-separated numbers"),field("B","1, -1","1–64 comma-separated numbers"))),
        new Recipe("dense","Neural · dense kernel","NeuralKernels.centered","Two inputs, two output units, one tap. Weight order is input-major, then two biases. No activation.",false,List.of(field("Input","1, 2","Exactly 2 values"),field("Weights","1, 0, 0, 1, 0, 0","Exactly 6 values"))),
        new Recipe("causal","Neural · causal kernel","NeuralKernels.causal / advanceHistory","One input, one output, three taps: current, prior, older, then bias. History advances after each call.",true,List.of(field("Input","1","Current sample"),field("Weights","1, 0.5, 0.25, 0","Exactly 4 values"))),
        new Recipe("tokens","Language · tokenize","TextTokens.folded / positioned","Compare accent-folded search tokens with original UTF-16 positional tokens.",false,List.of(field("Text","Café, rivers and roots.","At most 256 characters"))),
        new Recipe("pan","Audio · equal-power pan","AudioMath.powerLeft / powerRight","Compute channel gains for signed pan without playing audio.",false,List.of(field("Gain","1","0–4"),field("Pan","0","-1 to 1")))
    );
    public static Recipe get(String id){return RECIPES.stream().filter(r->r.id().equals(id)).findFirst().orElseThrow(()->new IllegalArgumentException("Unknown experiment"));}
    public static String forKind(BuilderProject.Kind kind){
        return switch(kind){case KEFLEX->"keflex";case OSCILLATOR->"tone";case PCM_PITCH->"pitch";default->null;};
    }
}
