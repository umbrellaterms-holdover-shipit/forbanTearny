package builder;

import java.nio.file.Path;
import java.util.*;

/** Readable generated example, actually compiled and executed in its own JVM. */
public final class BuilderExample {
    private BuilderExample(){}
    public static Path runtimeClasspath() throws Exception {
        return Path.of(PortTrace.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
    public static JavaBuild.Spec spec(Path workspace,String source) throws Exception {
        return new JavaBuild.Spec(workspace,Map.of("PulseGarden.java",source),List.of(runtimeClasspath()),"PulseGarden");
    }
    public static final String SOURCE="""
        import builder.PortTrace;

        public class PulseGarden {
            public static void main(String[] args) throws Exception {
                try (var trace = PortTrace.fromEnvironment()) {
                    var value = trace.port("source.value", PortTrace.Kind.PRODUCED);
                    var sentA = trace.port("edge.a", PortTrace.Kind.SENT);
                    var sentB = trace.port("edge.b", PortTrace.Kind.SENT);
                    var received = trace.port("transform.in", PortTrace.Kind.ACCEPTED);
                    var output = trace.port("transform.out", PortTrace.Kind.PRODUCED);
                    var sentC = trace.port("edge.c", PortTrace.Kind.SENT);
                    var sink = trace.port("sink.in", PortTrace.Kind.ACCEPTED);
                    var failed = trace.port("reject.in", PortTrace.Kind.FAILED);
                    var idle = trace.port("source.idle", PortTrace.Kind.PRODUCED);
                    trace.start();
                    int tick = 0;
                    while (true) {
                        Object input = switch (tick % 3) {
                            case 0 -> 0;
                            case 1 -> false;
                            default -> "";
                        };
                        value.activity();
                        sentA.activity();
                        received.activity();
                        String text = String.valueOf(input);
                        output.activity();
                        sentC.activity();
                        consume(text);
                        sink.activity();
                        if (tick % 4 == 0) {
                            sentB.activity();
                            try { reject(input); }
                            catch (IllegalArgumentException e) { failed.activity(); }
                        }
                        if (++tick % 12 == 0) System.out.println("Completed " + tick + " cycles.");
                        Thread.sleep(220);
                    }
                }
            }
            static void consume(String text) {
                if (text == null) throw new IllegalArgumentException();
            }
            static void reject(Object value) {
                throw new IllegalArgumentException("Example rejected branch");
            }
        }
        """;
}
