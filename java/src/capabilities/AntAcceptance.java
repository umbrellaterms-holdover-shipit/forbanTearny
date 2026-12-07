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
            case "backlog-sound-envelope" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundEnvelope",List.of("java/src/capabilities/SoundEnvelope.java"),"Supervisor acceptance passed; backlog-sound-envelope");
            case "backlog-sound-delay" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundDelay",List.of("java/src/capabilities/SoundDelay.java"),"Supervisor acceptance passed; backlog-sound-delay");
            case "backlog-sound-crossfade" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundCrossfade",List.of("java/src/capabilities/SoundCrossfade.java"),"Supervisor acceptance passed; backlog-sound-crossfade");
            case "backlog-sound-dynamics" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundDynamics",List.of("java/src/capabilities/SoundDynamics.java"),"Supervisor acceptance passed; backlog-sound-dynamics");
            case "backlog-sound-loop" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundLoop",List.of("java/src/capabilities/SoundLoop.java"),"Supervisor acceptance passed; backlog-sound-loop");
            case "backlog-sound-period" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundPeriod",List.of("java/src/capabilities/SoundPeriod.java"),"Supervisor acceptance passed; backlog-sound-period");
            case "backlog-sound-onsets" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundOnsets",List.of("java/src/capabilities/SoundOnsets.java"),"Supervisor acceptance passed; backlog-sound-onsets");
            case "backlog-sound-pan" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$SoundSpatialPan",List.of("java/src/capabilities/SoundSpatialPan.java"),"Supervisor acceptance passed; backlog-sound-pan");
            case "backlog-genome-runs" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeRuns",List.of("java/src/capabilities/GenomeRuns.java"),"Supervisor acceptance passed; backlog-genome-runs");
            case "backlog-genome-distance" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeBitDistance",List.of("java/src/capabilities/GenomeBitDistance.java"),"Supervisor acceptance passed; backlog-genome-distance");
            case "backlog-genome-rotation" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeRotation",List.of("java/src/capabilities/GenomeRotation.java"),"Supervisor acceptance passed; backlog-genome-rotation");
            case "backlog-genome-splice" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeSplice",List.of("java/src/capabilities/GenomeSplice.java"),"Supervisor acceptance passed; backlog-genome-splice");
            case "backlog-genome-mask" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeMaskBlend",List.of("java/src/capabilities/GenomeMaskBlend.java"),"Supervisor acceptance passed; backlog-genome-mask");
            case "backlog-genome-motifs" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeMotifs",List.of("java/src/capabilities/GenomeMotifs.java"),"Supervisor acceptance passed; backlog-genome-motifs");
            case "backlog-genome-bitplanes" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeBitPlanes",List.of("java/src/capabilities/GenomeBitPlanes.java"),"Supervisor acceptance passed; backlog-genome-bitplanes");
            case "backlog-genome-diversity" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$GenomeDiversity",List.of("java/src/capabilities/GenomeDiversity.java"),"Supervisor acceptance passed; backlog-genome-diversity");
            case "backlog-passage-context" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageContext",List.of("java/src/capabilities/PassageContext.java"),"Supervisor acceptance passed; backlog-passage-context");
            case "backlog-passage-ngrams" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageNgrams",List.of("java/src/capabilities/PassageNgrams.java"),"Supervisor acceptance passed; backlog-passage-ngrams");
            case "backlog-passage-concordance" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageConcordance",List.of("java/src/capabilities/PassageConcordance.java"),"Supervisor acceptance passed; backlog-passage-concordance");
            case "backlog-passage-lines" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageLineMap",List.of("java/src/capabilities/PassageLineMap.java"),"Supervisor acceptance passed; backlog-passage-lines");
            case "backlog-passage-overlap" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageOverlap",List.of("java/src/capabilities/PassageOverlap.java"),"Supervisor acceptance passed; backlog-passage-overlap");
            case "backlog-passage-selection" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageSelection",List.of("java/src/capabilities/PassageSelection.java"),"Supervisor acceptance passed; backlog-passage-selection");
            case "backlog-passage-fusion" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageRankFusion",List.of("java/src/capabilities/PassageRankFusion.java"),"Supervisor acceptance passed; backlog-passage-fusion");
            case "backlog-passage-ranges" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PassageRanges",List.of("java/src/capabilities/PassageRanges.java"),"Supervisor acceptance passed; backlog-passage-ranges");
            case "backlog-graph-components" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphComponents",List.of("java/src/capabilities/PlayGraphComponents.java"),"Supervisor acceptance passed; backlog-graph-components");
            case "backlog-graph-walk" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphWalk",List.of("java/src/capabilities/PlayGraphWalk.java"),"Supervisor acceptance passed; backlog-graph-walk");
            case "backlog-graph-frontier" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayGraphFrontier",List.of("java/src/capabilities/PlayGraphFrontier.java"),"Supervisor acceptance passed; backlog-graph-frontier");
            case "backlog-evidence-entropy" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayEvidenceEntropy",List.of("java/src/capabilities/PlayEvidenceEntropy.java"),"Supervisor acceptance passed; backlog-evidence-entropy");
            case "backlog-thought-novelty" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayNoveltyArchive",List.of("java/src/capabilities/PlayNoveltyArchive.java"),"Supervisor acceptance passed; backlog-thought-novelty");
            case "backlog-population-selection" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayPopulationSelection",List.of("java/src/capabilities/PlayPopulationSelection.java"),"Supervisor acceptance passed; backlog-population-selection");
            case "backlog-muscle-signal" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlayMuscleSignal",List.of("java/src/capabilities/PlayMuscleSignal.java"),"Supervisor acceptance passed; backlog-muscle-signal");
            case "backlog-sensor-history" -> new Profile("java/tests/SupervisorProductBacklog.java","tests.SupervisorProductBacklog$PlaySensorHistory",List.of("java/src/capabilities/PlaySensorHistory.java"),"Supervisor acceptance passed; backlog-sensor-history");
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
