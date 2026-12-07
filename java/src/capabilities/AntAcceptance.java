package capabilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Independent planner-owned acceptance fixtures; candidate execution needs explicit run consent.
 * A temporary directory and stripped environment are NOT an operating-system sandbox. */
final class AntAcceptance {
    private AntAcceptance(){}
    static final String FIXTURE="java/tests/SupervisorCorpusIndexIoTest.java";
    static final String PROFILE="corpus-index-io";
    static final List<String> SOURCES=List.of("java/src/capabilities/NativeCorpus.java",
        "java/src/capabilities/CorpusImport.java","java/src/capabilities/CorpusRouting.java","java/src/shared/Json.java");
    static boolean required(Map<?,?> job){return job.containsKey("acceptance_test");}
    static String pin(Map<?,?> job){
        Map<?,?> spec=map(job.get("acceptance_test"));
        if(!PROFILE.equals(spec.get("profile"))||!spec.keySet().equals(Set.of("profile","fixture_blob")))
            throw new IllegalArgumentException("Unknown supervisor acceptance profile");
        String pin=text(spec,"fixture_blob");
        if(!pin.matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("Invalid supervisor fixture pin");
        return pin;
    }
    static void validate(Map<?,?> job){
        pin(job);
        if(!"code".equals(job.get("kind"))||!List.of(SOURCES.get(0)).equals(AntColony.strings(job.get("write_scope")))
            ||!List.of(SOURCES.get(0)).equals(AntColony.strings(job.get("required_files"))))
            throw new IllegalArgumentException("Acceptance implementation scope must exclude fixtures");
    }
    static Map<String,Object> result(String status,String detail){
        return Map.of("status",status,"check","supervisor-acceptance","diagnostics",detail,"reason",detail);
    }
    static Map<String,Object> merge(Map<String,Object> compile,Map<String,Object> test){
        var out=new LinkedHashMap<String,Object>(compile);
        out.put("acceptance",test);
        if(!"passed".equals(test.get("status"))){
            out.put("status",test.get("status"));out.put("reason",test.get("reason"));
            out.put("diagnostics","Supervisor acceptance failure:\n"+test.get("diagnostics"));
        }
        return out;
    }
    static Map<String,Object> staged(AntWorkspace ws,Map<?,?> job,String compiler,Object lock)throws Exception{
        Map<String,byte[]> snapshot;
        synchronized(lock){snapshot=workingJava(ws.root);}
        for(var e:ws.changes.entrySet())if(javaSource(e.getKey())){
            if(e.getValue()==null)snapshot.remove(e.getKey());else snapshot.put(e.getKey(),e.getValue());
        }
        return run(ws.root,ws.folder,job,snapshot,compiler);
    }
    static Map<String,Object> run(Path root,Path folder,Map<?,?> job,Map<String,byte[]> snapshot,String configured)throws Exception{
        String hash=pin(job);
        // Source of truth is the committed, pinned fixture, never the ant's
        // workspace or a test it generated itself.
        String actual=inventory(root,revision(root)).get(FIXTURE);
        if(!hash.equals(actual))return result("blocked","Supervisor fixture pin mismatch");
        byte[] fixture=committedBytes(root,hash);
        if(!Arrays.equals(normalize(fixture),normalize(snapshot.get(FIXTURE))))
            return result("blocked","Supervisor fixture differs from committed source");
        Path temp=Files.createTempDirectory("ant-acceptance-");
        try{
            Path source=Files.createDirectory(temp.resolve("source")),classes=Files.createDirectory(temp.resolve("classes"));
            Path empty=Files.createDirectory(temp.resolve("empty")),home=Files.createDirectory(temp.resolve("home"));
            String suffix=System.getProperty("os.name").startsWith("Windows")?".exe":"";
            Path javac=configured==null||configured.isBlank()?Path.of(System.getProperty("java.home"),"bin","javac"+suffix):Path.of(configured);
            javac=javac.toAbsolutePath().normalize();Path java=javac.resolveSibling("java"+suffix);
            if(!Files.isRegularFile(javac)||!Files.isRegularFile(java))return result("blocked","Installed JDK compiler/runtime unavailable");
            List<String> argv=new ArrayList<>(List.of(javac.toString(),"--release","17","-proc:none","-encoding","UTF-8",
                "-classpath",empty.toString(),"-sourcepath",empty.toString(),"-d",classes.toString()));
            for(String path:SOURCES){
                byte[] bytes=snapshot.get(path);if(bytes==null)return result("blocked","Acceptance source missing: "+path);
                Path target=source.resolve(path);Files.createDirectories(target.getParent());Files.write(target,bytes);argv.add(target.toString());
            }
            Path test=source.resolve(FIXTURE);Files.createDirectories(test.getParent());Files.write(test,fixture);argv.add(test.toString());
            Command compilation=AntReviewedTests.boundedProcess(temp,home,argv,120);
            String diagnostics=AntReviewedTests.clean(compilation.output(),temp);
            if(compilation.code()!=0)return result("failed",diagnostics);
            Command execution=AntReviewedTests.boundedProcess(temp,home,List.of(java.toString(),"-ea","-Xmx512m","-Djava.awt.headless=true",
                "-Duser.home="+home,"-Djava.io.tmpdir="+home,"-classpath",classes.toString(),"tests.SupervisorCorpusIndexIoTest"),150);
            String output=AntReviewedTests.clean(execution.output(),temp);
            atomic(folder.resolve("acceptance-test.txt"),output.getBytes(StandardCharsets.UTF_8));
            // Normal test failure includes the assertion and stack trace. Do
            // not accept an early zero exit without the fixture's success line.
            boolean passed=execution.code()==0&&output.contains("Supervisor corpus acceptance passed;");
            return result(passed?"passed":"failed",output.isBlank()?"Acceptance test produced no output":output);
        }catch(IOException e){return result("blocked","Acceptance process unavailable: "+e.getClass().getSimpleName());}
        finally{removeTree(temp);}
    }
}
