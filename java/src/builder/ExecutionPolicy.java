package builder;

/** Explicit execution policy for the supported node kinds. */
public final class ExecutionPolicy {
    private ExecutionPolicy(){}
    public enum Lane { INLINE, WORKER, DELAY, EDT }
    public static Lane lane(BuilderProject.Kind kind){
        return switch(kind){
            case KEFLEX,OSCILLATOR,PCM_PITCH,PCM_RMS,CUSTOM,WORKER -> Lane.WORKER;
            case DELAY -> Lane.DELAY;
            case NUMBER,WAVEFORM -> Lane.EDT;
            default -> Lane.INLINE;
        };
    }
    public static boolean queued(BuilderProject.Kind kind){return lane(kind)!=Lane.INLINE;}
    public static int capacity(BuilderProject.Kind kind){return lane(kind)==Lane.DELAY?8:16;}
    public static String description(BuilderProject.Kind kind){
        return switch(lane(kind)){case INLINE->"Inline";case WORKER->"Serial worker";case DELAY->"Delayed FIFO";case EDT->"UI mailbox";};
    }
}
