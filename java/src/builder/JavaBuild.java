package builder;

import shared.CompilerDiscovery;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Compile trusted explicit source sets and launch separate JVMs, never via a shell. */
public final class JavaBuild {
    private JavaBuild(){}
    public record Jdk(Path javac,Path java) {}
    public record Spec(Path workspace,Map<String,String> sources,List<Path> classpath,String main) {
        public Spec {
            workspace=workspace.toAbsolutePath().normalize();
            sources=Map.copyOf(sources); classpath=List.copyOf(classpath);
            if(sources.isEmpty() || !main.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*"))
                throw new IllegalArgumentException("Invalid source set or main class");
        }
    }
    public record Build(Path directory,Path classes,Jdk jdk,Spec spec,String fingerprint) {}
    public record Result(Build build,int exitCode,String diagnostics) { public boolean success(){return build!=null;} public List<CompilerDiagnostics.Entry> entries(){return CompilerDiagnostics.parse(diagnostics);} }
    public static Jdk selected(Path javac) throws IOException {
        javac=javac.toAbsolutePath().normalize();
        if(!CompilerDiscovery.valid(javac))throw new IOException("Select a local javac executable.");
        Path java=javac.resolveSibling(javac.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")?"java.exe":"java");
        if(!Files.isRegularFile(java))throw new IOException("Matching java executable is missing.");
        return new Jdk(javac,java);
    }
    private static String fingerprint(Spec spec,Jdk jdk,Control control)throws IOException,InterruptedException {
        return BuildFingerprint.compute(spec.sources(),spec.classpath(),spec.main(),jdk.javac(),jdk.java(),control::cancelled);
    }
    public static Jdk discover() throws IOException {
        for(var choice:CompilerDiscovery.discover()){
            if(choice.executable()==null || choice.executable().isBlank()) continue;
            Path javac=Path.of(choice.executable()).toAbsolutePath();
            Path java=javac.resolveSibling(javac.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")?"java.exe":"java");
            if(Files.isRegularFile(java)) return new Jdk(javac,java);
        }
        throw new IOException("No installed JDK with java and javac found.");
    }
    public static final class Control {
        private final AtomicReference<Process> active=new AtomicReference<>();
        private volatile boolean cancelled;
        public void cancel(){cancelled=true;Process p=active.get();if(p!=null)p.destroyForcibly();}
        public boolean cancelled(){return cancelled;}
        private void attach(Process p) {
            active.set(p);
            if(cancelled) p.destroyForcibly();
        }
        private void detach(Process p){active.compareAndSet(p,null);}
    }
    public static Result compile(Spec spec,Jdk jdk,Control control) throws IOException,InterruptedException {
        return compile(spec,jdk,control,null);
    }
    public static Result compile(Spec spec,Jdk jdk,Control control,Build previous) throws IOException,InterruptedException {
        if(control.cancelled()) throw new InterruptedException("Cancelled");
        String key=fingerprint(spec,jdk,control);
        if(previous!=null && key.equals(previous.fingerprint()) && spec.workspace().equals(previous.spec().workspace())
                && Files.isRegularFile(previous.classes().resolve(spec.main().replace('.','/')+".class")))
            return new Result(previous,0,"Reused last successful build (identical input fingerprint).");
        Files.createDirectories(spec.workspace());
        Path build=Files.createTempDirectory(spec.workspace(),"build-");
        Path src=Files.createDirectory(build.resolve("src")), classes=Files.createDirectory(build.resolve("classes"));
        List<String> args=new ArrayList<>(List.of(jdk.javac().toString(),"-encoding","UTF-8","-proc:none","-XDrawDiagnostics","-d",classes.toString()));
        if(!spec.classpath().isEmpty()) args.addAll(List.of("-classpath",classpath(spec.classpath())));
        for(var e:new TreeMap<>(spec.sources()).entrySet()){
            Path relative=Path.of(e.getKey());
            Path file=src.resolve(relative).normalize();
            if(relative.isAbsolute() || !file.startsWith(src) || !e.getKey().endsWith(".java") || !relative.equals(relative.normalize()))
                throw new IOException("Invalid Java source path");
            Files.createDirectories(file.getParent());
            Files.writeString(file,e.getValue(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            args.add(file.toString());
        }
        StringBuilder log=new StringBuilder();
        Process p=new ProcessBuilder(args).directory(build.toFile()).redirectErrorStream(true).start();
        control.attach(p);
        Thread drain=drain(p.getInputStream(),line->append(log,line));
        try{
            int code=p.waitFor(); drain.join(2000);
            if(control.cancelled()) throw new InterruptedException("Cancelled");
            if(code!=0)return new Result(null,code,read(log));
            if(!Files.isRegularFile(classes.resolve(spec.main().replace('.','/')+".class")))
                return new Result(null,1,read(log)+"\nMain class not produced: "+spec.main());
            if(!key.equals(fingerprint(spec,jdk,control)))
                return new Result(null,1,read(log)+"\nBuild dependencies changed during compilation. Rebuild.");
            return new Result(new Build(build,classes,jdk,spec,key),0,read(log));
        }finally{
            if(p.isAlive())p.destroyForcibly();
            control.detach(p);
        }
    }
    public static Process launch(Build build,String token,Consumer<String> output,Control control) throws IOException,InterruptedException {
        if(control.cancelled()) throw new IOException("Cancelled");
        if(!build.fingerprint().equals(fingerprint(build.spec(),build.jdk(),control)))
            throw new IOException("Build inputs changed since compilation. Build again.");
        List<Path> cp=new ArrayList<>();cp.add(build.classes());cp.addAll(build.spec().classpath());
        ProcessBuilder pb=new ProcessBuilder(build.jdk().java().toString(),"-cp",classpath(cp),build.spec().main())
                .directory(build.directory().toFile()).redirectErrorStream(true);
        pb.environment().remove("PLAYGROUND_BUILDER_TRACE");
        if(token!=null&&!token.isEmpty())pb.environment().put("PLAYGROUND_BUILDER_TRACE",token);
        Process p=pb.start();control.attach(p);
        drain(p.getInputStream(),output);
        p.onExit().thenRun(()->control.detach(p));
        return p;
    }
    static String classpath(List<Path> files){
        return String.join(File.pathSeparator,files.stream().map(p->p.toAbsolutePath().normalize().toString()).toList());
    }
    /** Drain continuously with bounded line storage; no unbounded readLine on child output. */
    static Thread drain(InputStream input,Consumer<String> sink){
        Thread t=new Thread(()->{
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
                char[] buffer=new char[4096]; StringBuilder line=new StringBuilder(); int n;
                while((n=reader.read(buffer))!=-1) for(int i=0;i<n;i++){
                    char c=buffer[i];
                    if(c=='\n'){sink.accept(line.toString());line.setLength(0);}
                    else if(c!='\r' && line.length()<8192)line.append(c);
                }
                if(!line.isEmpty())sink.accept(line.toString());
            }catch(IOException ignored){}
        },"builder-process-output");
        t.setDaemon(true);t.start();return t;
    }
    static void append(StringBuilder log,String line){
        synchronized(log){log.append(line).append('\n');if(log.length()>65536)log.delete(0,log.length()-65536);}
    }
    static String read(StringBuilder log){synchronized(log){return log.toString();}}
}
