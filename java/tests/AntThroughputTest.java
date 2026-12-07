package capabilities;
import shared.Json;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.file.*;
import static capabilities.AntWorkspace.*;
public final class AntThroughputTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        var bulky=Map.of("preloaded",List.of(Map.of("text","x".repeat(90000))),"verification",Map.of("status","failed","diagnostics","missing symbol"),"missing_deliverables",List.of("fixture.java"));
        Object bounded=AntWorkingMemory.boundedEvidence(bulky,4000);
        String json=Json.write(bounded);
        check(json.length()<=4000&&json.contains("missing symbol")&&json.contains("fixture.java"),"Lost important evidence");
        check(Json.read(json) instanceof Map,"Evidence is not valid JSON");
        var memory=new AntWorkingMemory("system",Map.of("objective","write code"));
        memory.record(Map.of("tool","read"),bulky);
        check(AntWorkingMemory.savedEvidence(memory.checkpoint(bulky).get("latest")) instanceof Map,"Checkpoint evidence lost");
        Path root=Files.createTempDirectory("ant-throughput-");
        ExecutorService pool=Executors.newFixedThreadPool(5);
        CountDownLatch entered=new CountDownLatch(4),release=new CountDownLatch(1);
        AtomicInteger running=new AtomicInteger(),peak=new AtomicInteger();
        try{
            git(root,"init","-q");Files.createDirectories(root.resolve("docs"));Files.createDirectories(root.resolve("jobs"));
            Files.writeString(root.resolve("docs/PLAYGROUND-PLAN.md"),"# Fixture\n");
            json(root.resolve("jobs/board.json"),Map.of("schema",1,"jobs",List.of()));
            git(root,"add",".");git(root,"-c","user.name=Fixture","-c","user.email=fixture@example.invalid","commit","-qm","fixture");
            var colony=new AntColony(root,e->{},(op,ok)->{});
            List<Future<Map<String,Object>>> tasks=new ArrayList<>();
            for(int i=0;i<5;i++){int id=i;tasks.add(pool.submit(()->colony.compileWithSlot("fixture-"+id,"verify","synthetic",()->{
                int active=running.incrementAndGet();peak.accumulateAndGet(active,Math::max);entered.countDown();
                try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("Fixture release timeout");return Map.of("status","passed");}
                finally{running.decrementAndGet();}
            })));}
            check(entered.await(10,TimeUnit.SECONDS),"Compiler slots are still serialized");
            check(num(colony.snapshot().get("compiler_active"))==4&&peak.get()==4,"Compiler bound incorrect");
            release.countDown();for(var task:tasks)check("passed".equals(task.get(10,TimeUnit.SECONDS).get("status")),"Compiler task failed");
            check(peak.get()==4&&num(colony.snapshot().get("compiler_active"))==0,"Permit leak or bound exceeded");
            Path stage=Files.createDirectory(root.resolve("stage"));
            AntWorkspace.writeCompilerSnapshot(stage,Map.of("java/src/Example.java","class Example {}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            check(Files.exists(stage.resolve("java/src/Example.java")),"Compiler snapshot missing");
        }finally{release.countDown();pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);removeTree(root);}
        System.out.println("AntThroughputTest passed");
    }
}
