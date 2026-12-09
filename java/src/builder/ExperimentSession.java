package builder;

import shared.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/** Compiles a small child harness and maintains its state until explicit reset/close.
 * Not a security sandbox. Only fixed, curated experiments are exposed. */
public final class ExperimentSession implements AutoCloseable {
    public record Result(boolean ok,Object value,String error,long nanos){}
    private static final String PREFIX="LAB_RESULT ";
    private final JavaBuild.Control control=new JavaBuild.Control();
    private final BlockingQueue<String> replies=new ArrayBlockingQueue<>(4);
    private final String token=UUID.randomUUID().toString().replace("-","");
    private Process process;
    private BufferedWriter input;
    private JavaBuild.Build build;
    private volatile boolean closed;
    public static final String SOURCE="""
        import java.io.*;
        import java.nio.charset.StandardCharsets;
        import java.util.*;
        import shared.Json;
        import builder.ExperimentOperations;
        public class ExperimentHarness {
            public static void main(String[] args) throws Exception {
                String token = System.getenv("PLAYGROUND_BUILDER_TRACE");
                var operations = new ExperimentOperations();
                var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
                System.out.println("LAB_RESULT " + token + " READY");
                String line;
                while ((line = reader.readLine()) != null) {
                    long began = System.nanoTime();
                    Map<String,Object> result = new LinkedHashMap<>();
                    try {
                        var request = (List<?>)Json.read(line);
                        var fields = (List<?>)request.get(1);
                        var values = fields.stream().map(x -> (String)x).toList();
                        result.put("value", operations.invoke((String)request.get(0), values));
                        result.put("ok", true);
                    } catch (Exception ex) {
                        result.put("ok", false);
                        result.put("error", ex.getClass().getSimpleName() + ": " + ex.getMessage());
                    }
                    result.put("nanos", System.nanoTime() - began);
                    String payload = Json.write(result);
                    if (payload.length() > 7000) payload = "{\\"ok\\":false,\\"error\\":\\"Result exceeds output limit\\",\\"nanos\\":0}";
                    System.out.println("LAB_RESULT " + token + " " + payload);
                }
            }
        }
        """;
    public void start(Path workspace,JavaBuild.Jdk jdk)throws Exception{
        if(closed||process!=null)throw new IllegalStateException("Session cannot start");
        var spec=new JavaBuild.Spec(workspace,Map.of("ExperimentHarness.java",SOURCE),List.of(BuilderExample.runtimeClasspath()),"ExperimentHarness");
        var result=JavaBuild.compile(spec,jdk,control);
        if(!result.success())throw new IOException(result.diagnostics());
        build=result.build();
        process=JavaBuild.launch(build,token,line->{
            String prefix=PREFIX+token+" ";
            if(line.startsWith(prefix)&&!replies.offer(line.substring(prefix.length())))control.cancel();
        },control);
        input=new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),StandardCharsets.UTF_8));
        if(!"READY".equals(reply()))throw new IOException("Experiment handshake failed");
    }
    public Result invoke(String id,List<String> args)throws Exception{
        if(closed||process==null)throw new IOException("Experiment session is not running");
        ExperimentCatalog.get(id);
        String request=Json.write(List.of(id,args));if(request.length()>4096)throw new IllegalArgumentException("Input exceeds limit");
        input.write(request);input.newLine();input.flush();
        Object decoded=Json.read(reply());
        if(!(decoded instanceof Map<?,?> m)||!(m.get("ok") instanceof Boolean ok)||!(m.get("nanos") instanceof Number n))throw new IOException("Invalid experiment response");
        return new Result(ok,m.get("value"),Objects.toString(m.get("error"),""),n.longValue());
    }
    private String reply()throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(System.nanoTime()<deadline&&!closed){
            String s=replies.poll(100,TimeUnit.MILLISECONDS);if(s!=null)return s;
            if(process!=null&&!process.isAlive())throw new IOException("Experiment child exited: "+process.exitValue());
        }
        close();throw new IOException("Experiment cancelled or timed out");
    }
    @Override public void close(){closed=true;control.cancel();}
}
