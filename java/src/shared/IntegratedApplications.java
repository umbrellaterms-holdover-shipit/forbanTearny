package shared;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** Launch full existing applications in isolated JVMs, using only installed local dependencies.
 * Application sources are separate from Playground's own source root. No network, Git, shell,
 * model calls, or package manager are invoked by this launcher. */
public final class IntegratedApplications {
    public enum App {
        OVERTONE("Overtone","Overtone",List.of("src"),List.of(),List.of(),null),
        GANGLION("Ganglion","Ganglion",List.of("src"),List.of(),List.of(),null),
        MARITIME("MaritimeAge","MaritimeGPU",List.of("src"),List.of("lib"),List.of("--enable-native-access=ALL-UNNAMED"),null),
        CHATTERBOX("Chatterbox","chatterbox.Main",List.of("oxygen/src","oxygen/jvm-src","desktop/src"),
            List.of("lib"),List.of(),"desktop/resources");
        public final String folder,main;
        final List<String> sourceRoots,libraryRoots,vm;
        final String resources;
        App(String folder,String main,List<String> sourceRoots,List<String> libraryRoots,List<String> vm,String resources){
            this.folder=folder;this.main=main;this.sourceRoots=sourceRoots;this.libraryRoots=libraryRoots;this.vm=vm;this.resources=resources;
        }
    }
    public record Layout(App app,Path original,Path sources,Path cache,Path jdk,boolean adopted,boolean oxygen,Path libraries){}
    public record Launch(Process process,Path log,boolean rebuilt,boolean adopted){}
    private IntegratedApplications(){}
    static Path localDir(Path root)throws IOException{
        Path p=root.toRealPath();
        if(!Files.isDirectory(p))throw new IOException("Not a directory");
        return p;
    }
    static Path child(Path root,String name)throws IOException{
        Path target=root.resolve(name).normalize();
        if(!target.startsWith(root))throw new IOException("Path escapes application");
        return target;
    }
    static List<String> roots(App app,Path source,boolean oxygen)throws IOException{
        if(app!=App.CHATTERBOX)return app.sourceRoots;
        if(Files.isDirectory(source.resolve("oxygen/src"))&&Files.isDirectory(source.resolve("oxygen/jvm-src"))&&Files.isDirectory(source.resolve("desktop/src")))return app.sourceRoots;
        if(!oxygen&&Files.isDirectory(source.resolve("src")))return List.of("src");
        throw new IOException("Consolidated Chatterbox source is incomplete.");
    }
    static String resources(App app,Path source,boolean oxygen)throws IOException{
        if(app!=App.CHATTERBOX)return null;
        return roots(app,source,oxygen).equals(app.sourceRoots)?"desktop/resources":"resources";
    }
    public static synchronized Layout prepare(Path playground,App app,Path jdk)throws Exception{
        return resolve(playground,app,jdk,app==App.CHATTERBOX);
    }
    public static Layout resolve(Path playground,App app,Path jdk,boolean oxygen)throws IOException{
        Path base=localDir(playground);
        Path source=localDir(base.resolve("applications").resolve(app.folder));
        if(!Files.isRegularFile(source.resolve("PLAYGROUND-SOURCE.txt")))throw new IOException("Consolidated application source missing from checkout");
        Path sibling=base.getParent().resolve(app.folder);
        // Preserve existing data/configuration without requiring the old source checkout.
        Path original=app==App.OVERTONE?base:(Files.isDirectory(sibling)?localDir(sibling):source);
        roots(app,source,oxygen);
        Path cache=base.resolve("java/out/integrated-apps").resolve(app.folder);
        Path selected=localDir(jdk);
        executable(selected,"java");executable(selected,"javac");
        return new Layout(app,original,source,cache,selected,true,oxygen,base.resolve("lib"));
    }
    static Path executable(Path jdk,String name)throws IOException{
        Path path=jdk.resolve("bin").resolve(name+(windows()?".exe":""));
        if(!Files.isRegularFile(path)||!Files.isExecutable(path))throw new IOException("Choose an installed JDK containing "+name);
        return path;
    }
    static boolean windows(){return System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows");}
    static List<Path> files(Path root,List<String> folders,String suffix)throws IOException{
        List<Path> result=new ArrayList<>();
        for(String folder:folders){
            Path dir=child(root,folder);
            if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing local folder: "+folder);
            try(Stream<Path> walk=Files.walk(dir)){
                for(Path path:walk.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(p)).sorted().toList()){
                    if(suffix==null||path.getFileName().toString().endsWith(suffix)){
                        if(!path.toRealPath().startsWith(root))throw new IOException("Linked source path denied");
                        result.add(path);
                    }
                }
            }
        }
        return List.copyOf(result);
    }
    // Each child application declares only the shared sources it actually consumes.
    // The normal Playground build already compiles these files in java/src.
    static List<String> sharedSources(App app){
        return switch(app){
            case OVERTONE -> List.of("capabilities/MaterialShelf.java","capabilities/MaterialAudio.java","shared/UsageTelemetry.java","shared/RepositoryRoot.java","shared/ErrorDetails.java","shared/Json.java","shared/TelemetryRevision.java");
            case GANGLION -> List.of("capabilities/NativeFileChannel.java","capabilities/BodyIpc.java","capabilities/KeflexBits.java","capabilities/NeuralKernels.java","capabilities/GraphTraversal.java","capabilities/NeuralWeights.java","capabilities/Pcm16.java","capabilities/AudioMath.java");
            case MARITIME -> List.of("capabilities/KeflexBits.java","capabilities/GenomeMaskBlend.java","capabilities/Pcm16.java","capabilities/AudioMath.java","capabilities/NativeFft.java");
            case CHATTERBOX -> List.of("capabilities/Pcm16.java","capabilities/AudioMath.java","capabilities/TextIdentity.java","capabilities/TextTokens.java");
        };
    }
    static List<Path> sources(Layout layout)throws IOException{
        List<Path> paths=new ArrayList<>(files(layout.sources,roots(layout.app,layout.sources,layout.oxygen),".java"));
        if(paths.isEmpty())throw new IOException("No local Java sources");
        Path common=layout.sources.getParent().getParent().resolve("java/src");
        for(String relative:sharedSources(layout.app)){
            Path file=child(common,relative);
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||!file.toRealPath().startsWith(common.toRealPath()))
                throw new IOException("Missing canonical shared source: "+relative);
            paths.add(file);
        }
        return List.copyOf(paths);
    }
    static boolean javafx(Path jar){return jar.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("javafx");}
    static boolean runtimeJar(App app,Path jar){
        String n=jar.getFileName().toString().toLowerCase(Locale.ROOT);
        if(app==App.GANGLION||app==App.OVERTONE)return false;
        if(app==App.CHATTERBOX)return javafx(jar)||n.startsWith("lwjgl");
        return n.startsWith("lwjgl")||n.startsWith("joml")||n.startsWith("jolt");
    }
    static List<Path> libraries(Layout layout,boolean compile)throws IOException{
        if(layout.app==App.GANGLION||layout.app==App.OVERTONE)return List.of();
        Path dir=layout.libraries;
        if(!Files.isDirectory(dir))throw new IOException("Missing merged Playground lib folder (no downloads attempted)");
        List<Path> paths=new ArrayList<>();
        Map<String,Path> names=new TreeMap<>();
        try(Stream<Path> children=Files.walk(dir,3)){
            for(Path p:children.filter(x->Files.isRegularFile(x)&&x.getFileName().toString().endsWith(".jar")).sorted().toList()){
                String n=p.getFileName().toString().toLowerCase(Locale.ROOT);
                if(!runtimeJar(layout.app,p)||n.matches(".*-(sources|javadoc)(-|\\.).*")||
                        (compile&&n.matches(".*-natives(-|\\.).*")))continue;
                Path old=names.putIfAbsent(n,p);
                if(old!=null){
                    if(Files.mismatch(old,p)!=-1)throw new IOException("Conflicting duplicate library: "+n);
                    continue;
                }
                paths.add(p);
            }
        }
        if(paths.isEmpty())throw new IOException("No application runtime JARs in merged lib");
        return List.copyOf(paths);
    }
    static List<Path> nativeDirectories(Path lib)throws IOException{
        Set<Path> dirs=new LinkedHashSet<>();
        dirs.add(lib);
        try(Stream<Path> walk=Files.walk(lib,3)){
            walk.filter(p->Files.isRegularFile(p)&&p.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(dll|so|dylib)"))
                .map(Path::getParent).sorted().forEach(dirs::add);
        }
        return List.copyOf(dirs);
    }
    static List<Path> resourceFiles(Layout layout)throws IOException{
        String dir=resources(layout.app,layout.sources,layout.oxygen);
        return dir==null?List.of():files(layout.sources,List.of(dir),".css");
    }
    static String classpath(Collection<Path> paths){
        return String.join(File.pathSeparator,paths.stream().map(Path::toString).toList());
    }
    static String arg(String value){
        if(value.indexOf('\n')>=0||value.indexOf('\r')>=0||value.indexOf('"')>=0)throw new IllegalArgumentException("Unsafe javac argument");
        return "\""+value.replace("\\","/")+"\"";
    }
    static List<String> compileArgs(Layout l,Path classes,List<Path> source,List<Path> jars){
        List<String> args=new ArrayList<>(List.of("-encoding","UTF-8","-proc:none","-d",classes.toString()));
        if(l.app!=App.CHATTERBOX)args.addAll(List.of("--release","17"));
        args.addAll(List.of("-classpath",jars.isEmpty()?classes.toString():classpath(jars)));
        for(Path file:source)args.add(file.toString());
        return args;
    }
    static List<String> launchArgs(Layout l,Path classes,List<Path> jars)throws IOException{
        List<String> args=new ArrayList<>();args.add(executable(l.jdk,"java").toString());
        args.addAll(l.app.vm);
        if(l.app==App.CHATTERBOX){
            List<Path> fx=jars.stream().filter(IntegratedApplications::javafx).toList();
            if(fx.stream().noneMatch(p->p.getFileName().toString().equalsIgnoreCase("javafx.controls.jar")))
                throw new IOException("Missing javafx.controls.jar in merged lib");
            args.add("-Dchatterbox.assets="+l.sources);
            args.addAll(List.of("--module-path",classpath(fx),"--add-modules","javafx.controls",
                    "--enable-native-access=javafx.graphics,ALL-UNNAMED",
                    "-Djava.library.path="+classpath(nativeDirectories(l.libraries))));
        }
        List<Path> cp=new ArrayList<>();cp.add(classes);
        for(Path jar:jars)if(l.app!=App.CHATTERBOX||!javafx(jar))cp.add(jar);
        args.addAll(List.of("-classpath",classpath(cp),l.app.main));
        if(l.app==App.CHATTERBOX&&l.oxygen)args.addAll(List.of("--oxygen-client","--ide-backend=true"));
        return List.copyOf(args);
    }
    static void hash(MessageDigest d,String s){d.update(s.getBytes(StandardCharsets.UTF_8));d.update((byte)0);}
    static String fingerprint(Layout l,List<Path> source,List<Path> jars,List<Path> resource)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        hash(d,"playground-app-build-3");hash(d,l.app.name());hash(d,l.jdk.toString());
        Path release=l.jdk.resolve("release");
        if(Files.isRegularFile(release))d.update(Files.readAllBytes(release));
        for(Path p:source){hash(d,l.sources.getParent().getParent().relativize(p).toString());byte[] bytes=Files.readAllBytes(p);hash(d,Integer.toString(bytes.length));d.update(bytes);}
        for(Path p:resource){hash(d,l.sources.relativize(p).toString());d.update(Files.readAllBytes(p));}
        for(Path p:jars){hash(d,p.toString());hash(d,Files.size(p)+":"+Files.getLastModifiedTime(p).toMillis());}
        return HexFormat.of().formatHex(d.digest());
    }
    static void copyResources(Layout l,Path classes,List<Path> resources)throws IOException{
        String relative=resources(l.app,l.sources,l.oxygen);
        if(relative==null)return;
        Path base=l.sources.resolve(relative);
        for(Path source:resources){
            Path to=classes.resolve(base.relativize(source));Files.createDirectories(to.getParent());Files.copy(source,to);
        }
    }
    static void remove(Path folder)throws IOException{
        if(!Files.exists(folder))return;
        try(Stream<Path> paths=Files.walk(folder)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
    }
    static void move(Path from,Path to)throws IOException{
        try{Files.move(from,to,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException ex){Files.move(from,to);}
    }
    public static synchronized Launch open(Layout l)throws Exception{
        List<Path> source=sources(l),runtime=libraries(l,false),compile=libraries(l,true),resources=resourceFiles(l);
        String key=fingerprint(l,source,runtime,resources);
        Files.createDirectories(l.cache);
        Path classes=l.cache.resolve(key),main=classes.resolve(l.app.main.replace('.','/')+".class");
        boolean rebuilt=!Files.isRegularFile(main);
        if(rebuilt){
            Path temp=Files.createTempDirectory(l.cache,"compile-"),output=temp.resolve("classes"),args=temp.resolve("javac.args"),log=l.cache.resolve("build.log");
            Files.createDirectory(output);
            try{
                Files.write(args,compileArgs(l,output,source,compile).stream().map(IntegratedApplications::arg).toList(),StandardCharsets.UTF_8);
                Process process=new ProcessBuilder(executable(l.jdk,"javac").toString(),"@"+args)
                    .directory(l.original.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
                try{
                    if(!process.waitFor(5,TimeUnit.MINUTES)){process.destroyForcibly();throw new IOException("Compilation timed out; see build.log");}
                }catch(InterruptedException ex){process.destroyForcibly();throw ex;}
                if(process.exitValue()!=0)throw new IOException("Compilation failed; inspect "+log);
                copyResources(l,output,resources);
                if(!Files.isRegularFile(output.resolve(l.app.main.replace('.','/')+".class")))throw new IOException("Application entry point not compiled");
                if(!key.equals(fingerprint(l,sources(l),libraries(l,false),resourceFiles(l))))throw new IOException("Source changed while compiling; reopen to retry");
                if(Files.exists(classes))remove(classes);
                move(output,classes);
            }finally{remove(temp);}
        }
        Path log=Files.createTempFile(l.cache,"run-",".log");
        Process process=new ProcessBuilder(launchArgs(l,classes,runtime)).directory(l.original.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        process.getOutputStream().close();
        return new Launch(process,log,rebuilt,l.adopted);
    }
}
