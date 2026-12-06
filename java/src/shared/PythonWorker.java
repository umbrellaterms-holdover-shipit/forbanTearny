package shared;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

// One persistent worker per owning toy. Call request off the Swing EDT.
// Only one request is in flight; a transport failure terminates the session.
public final class PythonWorker implements AutoCloseable {
    private final Process process;
    private final InputStream input;
    private final OutputStream output;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"playground-python-io");t.setDaemon(true);return t;
    });
    private volatile boolean closed;
    private long nextId;
    private static final int MAX_REQUEST=65536, MAX_RESPONSE=1048576;

    public static Path projectRoot() throws IOException {
        for(Path p=Path.of("").toAbsolutePath();p!=null;p=p.getParent())
            if(Files.isRegularFile(p.resolve("src/forbantearny/playground/worker.py"))
                &&Files.isRegularFile(p.resolve("pyproject.toml")))return p;
        throw new IOException("Open the forbanTearny repository root in IDEA");
    }

    private static Path executable(Path env) {
        Path win=env.resolve("Scripts/python.exe"), unix=env.resolve("bin/python");
        return Files.isRegularFile(win)?win:Files.isRegularFile(unix)?unix:null;
    }

    public static Path discover(Path root) throws IOException {
        String override=System.getenv("FORBANTEARNY_PYTHON");
        if(override!=null&&!override.isBlank()){
            Path p=Path.of(override);if(!p.isAbsolute())p=root.resolve(p);
            if(Files.isDirectory(p))p=executable(p);
            if(p==null||!Files.isRegularFile(p))throw new IOException("Invalid FORBANTEARNY_PYTHON");
            return p.toAbsolutePath();
        }
        Set<Path> found=new LinkedHashSet<>();
        try(var children=Files.list(root)){
            for(Path p:children.toList())if(Files.isRegularFile(p.resolve("pyvenv.cfg"))){
                Path exe=executable(p);if(exe!=null)found.add(exe.toAbsolutePath().normalize());
            }
        }
        if(found.size()!=1)throw new IOException(found.isEmpty()?"No existing repository virtualenv found. Choose its Python executable.":"Multiple virtualenvs found. Choose the intended Python executable.");
        return found.iterator().next();
    }

    public PythonWorker(Path root, Path interpreter) throws IOException {
        if(!Files.isRegularFile(interpreter))throw new IOException("Python executable does not exist");
        ProcessBuilder pb=new ProcessBuilder(interpreter.toAbsolutePath().toString(),"-u","-m","forbantearny.playground.worker");
        pb.directory(root.toFile());
        pb.environment().put("PYTHONPATH",root.resolve("src").toString());
        pb.environment().put("PYTHONIOENCODING","utf-8");
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        process=pb.start();input=process.getInputStream();output=process.getOutputStream();
    }

    public synchronized Object request(String action, Map<String,?> fields) throws IOException {
        String operation="invoke".equals(action)&&fields.get("operation") instanceof String s?s:action;
        try{
            Object result=requestRaw(action,fields);
            observeAsync(operation,result);
            return result;
        }catch(IOException|RuntimeException ex){UsageTelemetry.requestFailure(operation,ex);throw ex;}
    }
    private Object requestRaw(String action, Map<String,?> fields) throws IOException {
        if(closed)throw new IOException("Worker is closed");
        Map<String,Object> msg=new LinkedHashMap<>(fields);
        String id=Long.toString(++nextId);msg.put("version",1);msg.put("id",id);msg.put("action",action);
        byte[] frame=(Json.write(msg)+"\n").getBytes(StandardCharsets.UTF_8);
        if(frame.length>MAX_REQUEST)throw new IOException("Request exceeds protocol limit");
        Future<Object> f;
        try { f=io.submit(()->exchange(frame,id)); }
        catch(RejectedExecutionException ex){throw new IOException("Worker is closed",ex);}
        try{return f.get(30,TimeUnit.SECONDS);}
        catch(TimeoutException ex){close();f.cancel(true);throw new IOException("Worker timed out; operation outcome unknown, session stopped",ex);}
        catch(InterruptedException ex){close();f.cancel(true);Thread.currentThread().interrupt();throw new IOException("Interrupted; operation outcome unknown",ex);}
        catch(ExecutionException ex){
            if(ex.getCause() instanceof RemoteError remote)throw remote;
            close();throw new IOException("Worker connection failed; operation outcome unknown: "+ex.getCause(),ex.getCause());
        }
    }

    private Object exchange(byte[] frame,String id) throws IOException {
        output.write(frame);output.flush();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        while(true){
            int b=input.read();
            if(b<0)throw new EOFException("Python exited");
            if(b=='\n')break;
            if(bytes.size()>=MAX_RESPONSE-1)throw new IOException("Response exceeds limit");
            bytes.write(b);
        }
        Object parsed=Json.read(bytes.toString(StandardCharsets.UTF_8));
        if(!(parsed instanceof Map<?,?> m)||!id.equals(m.get("id")))throw new IOException("Invalid response id");
        if(Boolean.TRUE.equals(m.get("ok")))return m.get("result");
        if(Boolean.FALSE.equals(m.get("ok"))&&m.get("error") instanceof Map<?,?> error)
            throw new RemoteError(error.get("type")+": "+error.get("message"),error.get("diagnostic")!=null?error.get("diagnostic"):Map.of("type",String.valueOf(error.get("type"))));
        throw new IOException("Malformed response");
    }

    public Object call(String name,String operation,Object... args) throws IOException {
        long began=System.nanoTime();boolean ok=false;
        try{
            Object result=request("invoke",Map.of("name",name,"operation",operation,"args",Arrays.asList(args)));
            ok=true;return result;
        }finally{UsageTelemetry.operation(operation,ok,(System.nanoTime()-began)/1_000_000);}
    }
    public void open(String capability,String name) throws IOException {
        request("open",Map.of("capability",capability,"name",name));
    }
    public boolean alive(){return !closed&&process.isAlive();}
    public static final class RemoteError extends IOException {
        final Map<String,Object> diagnostic;
        RemoteError(String message){this(message,null);}
        RemoteError(String message,Object detail){super(message);diagnostic=ErrorDetails.python(detail);}
    }
    private final Map<String,Object> lastAsync=new HashMap<>();
    private void observeAsync(String operation,Object result){
        if(!(result instanceof Map<?,?> m))return;
        if(operation.startsWith("mic-")){
            Map<?,?> mic=m.get("mic") instanceof Map<?,?> nested?nested:m;
            if(mic.containsKey("error"))async("mic-stream",mic.get("error"),mic.get("diagnostic"));
        }else if(m.containsKey("live")&&m.containsKey("error")){
            async("tone-stream",m.get("error"),m.get("diagnostic"));
        }else if(("scan".equals(operation)||"progress".equals(operation)||"stop".equals(operation))&&m.containsKey("running")){
            async("corpus-scan","failed".equals(m.get("outcome"))?Boolean.TRUE:null,m.get("diagnostic"));
        }
    }
    private void async(String stage,Object error,Object diagnostic){
        if(error==null){lastAsync.remove(stage);return;}
        Object safe=ErrorDetails.python(diagnostic);
        if(!Objects.equals(lastAsync.put(stage,safe),safe))UsageTelemetry.asyncFailure(stage,safe);
    }

    @Override public void close(){
        closed=true;process.destroyForcibly();io.shutdownNow();
    }
}
