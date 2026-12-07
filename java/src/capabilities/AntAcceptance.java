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
    record Profile(String fixture,String main,List<String> sources,String success){}
    static Profile profile(Map<?,?> job){
        String name=text(map(job.get("acceptance_test")),"profile");
        return switch(name){
            case PROFILE -> new Profile(FIXTURE,"tests.SupervisorCorpusIndexIoTest",SOURCES,"Supervisor corpus acceptance passed;");
            case "byte-entropy" -> new Profile("java/tests/SupervisorByteMaterialContractTest.java","tests.SupervisorByteMaterialContractTest",List.of("java/src/capabilities/ByteMaterial.java"),"Supervisor acceptance passed; byte-entropy");
            case "graph-identity" -> new Profile("java/tests/SupervisorNativeGraphTraversalContractTest.java","tests.SupervisorNativeGraphTraversalContractTest",List.of("java/src/capabilities/NativeGraphTraversal.java"),"Supervisor acceptance passed; graph-identity");
            case "unicode-language" -> new Profile("java/tests/SupervisorNativeLanguageContractTest.java","tests.SupervisorNativeLanguageContractTest",List.of("java/src/capabilities/NativeLanguage.java"),"Supervisor acceptance passed; unicode-language");
            case "fft-convolution" -> new Profile("java/tests/SupervisorNativeFftContractTest.java","tests.SupervisorNativeFftContractTest",List.of("java/src/capabilities/NativeFft.java"),"Supervisor acceptance passed; fft-convolution");
            case "genetic-reset" -> new Profile("java/tests/SupervisorNativeGeneticsContractTest.java","tests.SupervisorNativeGeneticsContractTest",List.of("java/src/capabilities/NativeGenetics.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; genetic-reset");
            case "randomness-lags" -> new Profile("java/tests/SupervisorNativeRandomnessContractTest.java","tests.SupervisorNativeRandomnessContractTest",List.of("java/src/capabilities/NativeRandomness.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; randomness-lags");
            case "embedding-neighbors" -> new Profile("java/tests/SupervisorNativeEmbeddingsContractTest.java","tests.SupervisorNativeEmbeddingsContractTest",List.of("java/src/capabilities/NativeEmbeddings.java","java/src/capabilities/NativeKeflex.java"),"Supervisor acceptance passed; embedding-neighbors");
            case "quote-snapshot" -> new Profile("java/tests/SupervisorNativeQuoteAnchorsContractTest.java","tests.SupervisorNativeQuoteAnchorsContractTest",List.of("java/src/capabilities/NativeQuoteAnchors.java"),"Supervisor acceptance passed; quote-snapshot");
            case "sparse-large-counts" -> new Profile("java/tests/SupervisorSparseEvidenceContractTest.java","tests.SupervisorSparseEvidenceContractTest",List.of("java/src/capabilities/SparseEvidence.java"),"Supervisor acceptance passed; sparse-large-counts");
            case "word-feedback" -> new Profile("java/tests/SupervisorNativeWordGardenContractTest.java","tests.SupervisorNativeWordGardenContractTest",List.of("java/src/capabilities/NativeWordGarden.java"),"Supervisor acceptance passed; word-feedback");
            case "experiment-observations" -> new Profile("java/tests/SupervisorEvidenceExperimentGameContractTest.java","tests.SupervisorEvidenceExperimentGameContractTest",List.of("java/src/capabilities/EvidenceExperimentGame.java","java/src/capabilities/SparseEvidence.java"),"Supervisor acceptance passed; experiment-observations");
            case "neighborhood-links" -> new Profile("java/tests/SupervisorDocumentNeighborhoodContractTest.java","tests.SupervisorDocumentNeighborhoodContractTest",List.of("java/src/capabilities/DocumentNeighborhood.java","java/src/capabilities/NativeGraphTraversal.java","java/src/capabilities/NativeCorpus.java","java/src/capabilities/CorpusImport.java","java/src/capabilities/CorpusRouting.java","java/src/capabilities/CorpusExploration.java","java/src/shared/Json.java"),"Supervisor acceptance passed; neighborhood-links");
            default -> throw new IllegalArgumentException("Unknown supervisor acceptance profile");
        };
    }
    static boolean required(Map<?,?> job){return job.containsKey("acceptance_test");}
    static String pin(Map<?,?> job){
        Map<?,?> spec=map(job.get("acceptance_test"));
        if(!spec.keySet().equals(Set.of("profile","fixture_blob")))
            throw new IllegalArgumentException("Unknown supervisor acceptance profile");
        profile(job);
        String pin=text(spec,"fixture_blob");
        if(!pin.matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("Invalid supervisor fixture pin");
        return pin;
    }
    static void validate(Map<?,?> job){
        pin(job);String impl=profile(job).sources().get(0);
        if(!"code".equals(job.get("kind"))||!List.of(impl).equals(AntColony.strings(job.get("write_scope")))
            ||!List.of(impl).equals(AntColony.strings(job.get("required_files"))))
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
        String hash=pin(job);Profile profile=profile(job);String fixturePath=profile.fixture();
        // Source of truth is the committed, pinned fixture, never the ant's
        // workspace or a test it generated itself.
        String actual=inventory(root,revision(root)).get(fixturePath);
        if(!hash.equals(actual))return result("blocked","Supervisor fixture pin mismatch");
        byte[] fixture=committedBytes(root,hash);
        if(!Arrays.equals(normalize(fixture),normalize(snapshot.get(fixturePath))))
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
            for(String path:profile.sources()){
                byte[] bytes=snapshot.get(path);if(bytes==null)return result("blocked","Acceptance source missing: "+path);
                Path target=source.resolve(path);Files.createDirectories(target.getParent());Files.write(target,bytes);argv.add(target.toString());
            }
            Path test=source.resolve(fixturePath);Files.createDirectories(test.getParent());Files.write(test,fixture);argv.add(test.toString());
            Command compilation=AntReviewedTests.boundedProcess(temp,home,argv,120);
            String diagnostics=AntReviewedTests.clean(compilation.output(),temp);
            if(compilation.code()!=0)return result("failed",diagnostics);
            Command execution=AntReviewedTests.boundedProcess(temp,home,List.of(java.toString(),"-ea","-Xmx512m","-Djava.awt.headless=true",
                "-Duser.home="+home,"-Djava.io.tmpdir="+home,"-classpath",classes.toString(),profile.main()),150);
            String output=AntReviewedTests.clean(execution.output(),temp);
            atomic(folder.resolve("acceptance-test.txt"),output.getBytes(StandardCharsets.UTF_8));
            // Normal test failure includes the assertion and stack trace. Do
            // not accept an early zero exit without the fixture's success line.
            boolean passed=execution.code()==0&&output.contains(profile.success());
            return result(passed?"passed":"failed",output.isBlank()?"Acceptance test produced no output":output);
        }catch(IOException e){return result("blocked","Acceptance process unavailable: "+e.getClass().getSimpleName());}
        finally{removeTree(temp);}
    }
}
