package capabilities;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static capabilities.AntWorkspace.*;

/** Planner-authorized committed-source fixtures. NOT an OS sandbox.
 * Never execute staged model code. Review every executable source/dependency. */
final class AntReviewedTests {
    private AntReviewedTests(){}
    record Profile(String main,List<String> required,Set<String> optional){}
    private static final Map<String,Profile> PROFILES=Map.of(
        "corpus-benchmark",new Profile("NativeCorpusBenchmark",List.of("java/tests/NativeCorpusBenchmark.java","java/src/capabilities/NativeCorpus.java","java/src/capabilities/CorpusImport.java","java/src/capabilities/CorpusRouting.java","java/src/shared/Json.java"),Set.of()),
        "quote-anchors",new Profile("capabilities.NativeQuoteAnchorsTest",List.of("java/tests/NativeQuoteAnchorsTest.java","java/src/capabilities/NativeQuoteAnchors.java"),Set.of()),
        "error-summary",new Profile("UsageErrorSummaryTest",List.of("java/tests/UsageErrorSummaryTest.java","java/src/shared/UsageErrorSummary.java","java/src/shared/RepositoryRoot.java"),Set.of("java/src/shared/Json.java"))
    );
    static Profile validate(Map<?,?> job){
        String name=text(job,"test_profile"),rev=text(job,"test_revision");
        Profile p=PROFILES.get(name);
        if(p==null||!rev.matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("Unknown reviewed test profile or revision");
        var blobs=map(job.get("test_blobs"));
        Set<String> allowed=new HashSet<>(p.required());allowed.addAll(p.optional());
        if(!blobs.keySet().containsAll(p.required())||!allowed.containsAll(blobs.keySet()))
            throw new IllegalArgumentException("Reviewed test source set outside profile");
        for(var e:blobs.entrySet())if(!(e.getValue() instanceof String hash)||!hash.matches("[0-9a-f]{40,64}"))
            throw new IllegalArgumentException("Invalid reviewed source pin");
        return p;
    }
    static Map<String,Object> run(Path root,Path receipt,Map<?,?> job,String configured)throws Exception{
        Profile profile=validate(job);String rev=text(job,"test_revision");
        Map<String,String> inventory=compilerInventory(root,rev);
        var pins=map(job.get("test_blobs"));
        Path temp=Files.createTempDirectory("ant-reviewed-test-");
        try{
            Path source=Files.createDirectory(temp.resolve("source")),classes=Files.createDirectory(temp.resolve("classes"));
            Path empty=Files.createDirectory(temp.resolve("empty")),home=Files.createDirectory(temp.resolve("home"));
            String suffix=System.getProperty("os.name").startsWith("Windows")?".exe":"";
            Path javac=configured==null||configured.isBlank()?Path.of(System.getProperty("java.home"),"bin","javac"+suffix):Path.of(configured);
            javac=javac.toAbsolutePath().normalize();Path java=javac.resolveSibling("java"+suffix);
            if(!Files.isRegularFile(javac)||!Files.isRegularFile(java))return Map.of("status","blocked","check","reviewed-test","reason","Installed JDK compiler/runtime unavailable");
            List<String> argv=new ArrayList<>(List.of(javac.toString(),"--release","17","-proc:none","-encoding","UTF-8",
                "-classpath",empty.toString(),"-sourcepath",empty.toString(),"-d",classes.toString()));
            for(Object key:pins.keySet()){
                String path=text(key),hash=text(pins.get(path));
                if(!hash.equals(inventory.get(path)))return Map.of("status","blocked","check","reviewed-test","reason","Reviewed source pin mismatch: "+path);
                Path target=source.resolve(compilerName(path));atomic(target,committedBytes(root,hash));argv.add(target.toString());
            }
            Command compilation=boundedProcess(temp,home,argv,120);
            String diagnostics=clean(compilation.output(),temp);
            atomic(receipt.resolve("reviewed-javac.txt"),diagnostics.getBytes(StandardCharsets.UTF_8));
            if(compilation.code()!=0)return Map.of("status","failed","check","reviewed-test","phase","compile","reason","Reviewed fixture did not compile","output",diagnostics);
            long start=System.nanoTime();
            Command test=boundedProcess(temp,home,List.of(java.toString(),"-ea","-Xmx512m","-Djava.awt.headless=true",
                "-Duser.home="+home,"-Djava.io.tmpdir="+home,"-classpath",classes.toString(),profile.main()),150);
            String output=clean(test.output(),temp);
            atomic(receipt.resolve("reviewed-test.txt"),output.getBytes(StandardCharsets.UTF_8));
            Map<String,Object> report=new LinkedHashMap<>();
            report.put("status",test.code()==0?"passed":"failed");report.put("check","reviewed-test");report.put("phase","execution");
            report.put("test_profile",text(job,"test_profile"));report.put("test_revision",rev);report.put("exit_code",test.code());
            report.put("elapsed_ms",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));report.put("output",output);
            report.put("reason",test.code()==0?"Reviewed fixture exited successfully":"Reviewed fixture failed; inspect output");
            return report;
        }catch(IOException e){
            return Map.of("status","blocked","check","reviewed-test","reason","Reviewed process, source, timeout or output unavailable: "+e.getClass().getSimpleName());
        }finally{removeTree(temp);}
    }
    static String clean(byte[] output,Path temp){
        String s=new String(output,StandardCharsets.UTF_8).replace(temp.toString(),"<fixture>");
        return s.substring(0,Math.min(s.length(),12000));
    }
    static Command boundedProcess(Path cwd,Path home,List<String> argv,int seconds)throws Exception{
        final int cap=64*1024;
        ProcessBuilder pb=new ProcessBuilder(argv).directory(cwd.toFile()).redirectErrorStream(true);
        Map<String,String> env=pb.environment(),keep=new HashMap<>();
        for(String key:List.of("SystemRoot","WINDIR","SystemDrive"))if(env.containsKey(key))keep.put(key,env.get(key));
        env.clear();env.putAll(keep);
        for(String key:List.of("TMP","TEMP","TMPDIR","HOME","USERPROFILE"))env.put(key,home.toString());
        Process process=pb.start();
        ExecutorService reader=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"ant-reviewed-output");t.setDaemon(true);return t;});
        try{
            process.getOutputStream().close();
            Future<byte[]> read=reader.submit(()->{
                byte[] data=process.getInputStream().readNBytes(cap+1);
                if(data.length>cap){process.destroyForcibly();throw new IOException("Reviewed output cap");}
                return data;
            });
            if(!process.waitFor(seconds,TimeUnit.SECONDS))throw new IOException("Reviewed fixture timeout");
            byte[] data;
            try{data=read.get(5,TimeUnit.SECONDS);}
            catch(ExecutionException|TimeoutException e){throw new IOException("Reviewed output unavailable",e);}
            return new Command(process.exitValue(),data);
        }finally{
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            if(process.isAlive())process.destroyForcibly();
            process.waitFor(5,TimeUnit.SECONDS);reader.shutdownNow();
        }
    }
}
