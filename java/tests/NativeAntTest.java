package capabilities;

import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

public final class NativeAntTest {
    static void require(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("native-ant-test").toRealPath();
        try{
            Path attempt=root.resolve(".worker-ants/native/attempts/test");
            AntWorkspace ws=new AntWorkspace(root,"fixture",List.of("docs"),attempt,Map.of());
            ws.actions(List.of(Map.of("op","create","path","docs/a.md","text","hello\n")),true);
            ws.actions(List.of(Map.of("op","move","path","docs/a.md","to","docs/b.md","sha256",digestText("hello\n"))),false);
            require(ws.apply()==1&&Files.readString(root.resolve("docs/b.md")).equals("hello\n"));
            Map<?,?> j=readJson(attempt.resolve("apply.json"));
            json(attempt.resolve("apply.json"),Map.of("state","applying","files",j.get("files")));
            require(recover(root,attempt)&&!Files.exists(root.resolve("docs/b.md")));
            for(String p:List.of("../x.java","src/private.py","docs/NUL.txt","docs/a.key")){
                try{safe(p);throw new AssertionError("Unsafe path accepted");}catch(IllegalArgumentException expected){}
            }
            try{ws.actions(List.of(Map.of("op","create","path","src/x.py","text","pass")),true);throw new AssertionError("Scope");}
            catch(IllegalArgumentException expected){}
            AntWorkspace batch=new AntWorkspace(root,"fixture",List.of("docs"),root.resolve("batch"),Map.of());
            batch.actions(List.of(Map.of("op","create","path","docs/c.md","text","old old\nmiddle\nold\n")),true);
            var hits=batch.search("old","", "",40,30);
            require(((List<?>)hits.get("hits")).size()==2);
            String before=batch.changeFingerprint();
            try{
                batch.actions(List.of(Map.of("op","replace-all","path","docs/c.md","sha256",digestText("old old\nmiddle\nold\n"),"old","old","new","new","expected",2)),false);
                throw new AssertionError("Wrong count accepted");
            }catch(IllegalArgumentException expected){}
            require(before.equals(batch.changeFingerprint()));
            batch.actions(List.of(Map.of("op","replace-all","path","docs/c.md","sha256",digestText("old old\nmiddle\nold\n"),"old","old","new","new","expected",3)),false);
            require(batch.read("docs/c.md",1,10).get("text").equals("new new\nmiddle\nnew\n"));
            require(!before.equals(batch.changeFingerprint()));
            require(batch.save().size()==1&&Files.isRegularFile(root.resolve("batch/after/docs/c.md")));
            AntWorkingMemory memory=new AntWorkingMemory("system",Map.of("job","fixture"));
            memory.record(Map.of("tool","read","path","docs/a.md"),Map.of("text","source evidence A"));
            memory.record(Map.of("tool","list"),Map.of("paths",List.of("docs/b.md")));
            var messages=memory.messages(3,8,Map.of("changed",0),Map.of("text","source evidence B"));
            require(messages.stream().anyMatch(m->m.get("role").equals("assistant")&&m.get("content").contains("docs/a.md")));
            require(messages.stream().anyMatch(m->m.get("content").contains("source evidence A")));
            require(messages.stream().anyMatch(m->m.get("content").contains("source evidence B")));
            require(AntWorkingMemory.observationKey("read",Map.of("path","docs/a.md"),"same").equals(
                AntWorkingMemory.observationKey("read",Map.of("path","docs/a.md","start",1,"count",160,"remember","other"),"same")));
            require(!AntWorkingMemory.observationKey("read",Map.of("path","docs/a.md"),"same").equals(
                AntWorkingMemory.observationKey("read",Map.of("path","docs/a.md"),"changed")));
            require(AntInference.finishReason(Map.of("choices",List.of(Map.of("finish_reason","length")))).equals("length"));
            var compilers=shared.CompilerDiscovery.discover();
            require(compilers.get(0).equals(shared.CompilerDiscovery.AUTO)&&compilers.contains(shared.CompilerDiscovery.CHOOSE));
            // Reproduce the real compiler-workspace bug using a committed
            // credential-named class and a separate job-scoped source.
            Path repo=root.resolve("compiler-fixture");Files.createDirectories(repo);
            git(repo,"init","-q");
            atomic(repo.resolve("java/src/shared/PlaygroundCredentials.java"),"package shared; public class PlaygroundCredentials { public static int number(){return 7;} }\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            atomic(repo.resolve("java/tests/PlaygroundCredentialsTest.java"),"package shared; public class PlaygroundCredentialsTest {}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            atomic(repo.resolve("java/src/shared/Dependent.java"),"package shared; public class Dependent { int value=PlaygroundCredentials.number(); }\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            git(repo,"add","java");git(repo,"-c","user.name=Fixture","-c","user.email=fixture@example.invalid","commit","-qm","fixture");
            String rev=revision(repo);
            require(!inventory(repo,rev).containsKey("java/src/shared/PlaygroundCredentials.java"));
            require(compilerInventory(repo,rev).containsKey("java/src/shared/PlaygroundCredentials.java"));
            require(compilerInventory(repo,rev).containsKey("java/tests/PlaygroundCredentialsTest.java"));
            AntWorkspace checked=new AntWorkspace(repo,rev,List.of("java/src/shared"),root.resolve("compile-attempt"));
            try{checked.read("java/src/shared/PlaygroundCredentials.java",1,10);throw new AssertionError("Protected source read");}
            catch(IllegalArgumentException expected){}
            String source="java/src/shared/Dependent.java";
            checked.actions(List.of(Map.of("op","replace","path",source,"sha256",sha(checked.current(source)),"old","number();","new","number()+1;")),false);
            var verification=checked.verify("");
            require("passed".equals(verification.get("status")));
            require(((Number)verification.get("sources")).intValue()==3);
            // A prior disjoint uncommitted Java change is included in the final
            // compile and survives application without an intermediate commit.
            Path other=repo.resolve("java/src/shared/Other.java");
            atomic(other,"package shared; public class Other {}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            require("applied".equals(checked.applyVerified("").get("status")));
            require(Files.isRegularFile(other)&&Files.readString(repo.resolve(source)).contains("number()+1"));
            Map<String,Object> instruction=new LinkedHashMap<>();
            instruction.put("id","fixture-work");instruction.put("kind","code");
            String oldKey=digestText(shared.Json.write(instruction)+"\ninstruction");
            instruction.put("plan_ref",AntColony.PLAN_REF);
            AntColony.validatePlanReference(instruction,"## Ant work packages\n| "+(char)96+"fixture-work"+(char)96+" | Build 12 | Fixture |\n");
            require(oldKey.equals(AntColony.instructionKey(instruction,"fixture",false)));
            try{AntColony.validatePlanReference(instruction,"## No package");throw new AssertionError("Unplanned job accepted");}
            catch(IllegalArgumentException expected){}
            Path delivery=root.resolve("delivery");Files.createDirectories(delivery);
            Path attemptDir=delivery.resolve("00000000-0000-0000-0000-000000000001");
            AntWorkspace deliveryWs=new AntWorkspace(root,"fixture",List.of("docs"),attemptDir,Map.of());
            deliveryWs.actions(List.of(Map.of("op","create","path","docs/delivered.md","text","fixture")),true);
            deliveryWs.save();
            Map<?,?> deliveryReceipt=Map.of("attempt",attemptDir.getFileName().toString(),"status","candidate");
            require(num(AntDelivery.inspect(root,delivery,deliveryReceipt).get("staged"))==1);
            require(num(AntDelivery.inspect(root,delivery,deliveryReceipt).get("matching_checkout"))==0);
            deliveryWs.apply();
            require(num(AntDelivery.inspect(root,delivery,deliveryReceipt).get("matching_checkout"))==1);
            Path resumeRoot=root.resolve("resume");Files.createDirectories(resumeRoot);
            Path attempts=resumeRoot.resolve("attempts"), prior=attempts.resolve("00000000-0000-0000-0000-000000000002");
            AntWorkspace original=new AntWorkspace(resumeRoot,"fixture",List.of("docs"),prior,Map.of());
            original.actions(List.of(Map.of("op","create","path","docs/recovered.md","text","paid source")),true);original.save();
            AntWorkspace resumed=new AntWorkspace(resumeRoot,"fixture",List.of("docs"),resumeRoot.resolve("current"),Map.of());
            resumed.restrictWrites(List.of("docs/recovered.md"));
            AntResume.restore(resumed,attempts,prior.getFileName().toString(),Map.of("docs/recovered.md",digestText("paid source")));
            require(AntResume.missing(resumed,List.of("docs/recovered.md")).isEmpty());
            require(AntResume.missing(resumed,List.of("docs/missing.md")).size()==1);
            require(resumed.read("docs/recovered.md",1,500).get("text").equals("paid source"));
            require(resumed.apply()==1);
            // Recover from successful archived tool results with no prior
            // workspace, never duplicate the turn_result, verify final pin.
            String archivedId="00000000-0000-0000-0000-000000000003";
            Path archived=resumeRoot.resolve("telemetry/conversations/native-"+archivedId+".jsonl");
            Map<String,Object> create=Map.of("tool","actions","actions",List.of(Map.of("op","create","path","docs/archive.md","text","old old")));
            Map<String,Object> replace=Map.of("tool","actions","actions",List.of(Map.of("op","replace-all","path","docs/archive.md","old","old","new","new","expected",2,"sha256",digestText("old old"))));
            AntInference.append(archived,Map.of("event","tool_result","command",create,"result",Map.of("count",1)));
            AntInference.append(archived,Map.of("event","turn_result","command",create,"result",Map.of("count",1)));
            AntInference.append(archived,Map.of("event","tool_result","command",replace,"result",Map.of("count",1)));
            AntWorkspace archivedWs=new AntWorkspace(resumeRoot,"fixture",List.of("docs"),resumeRoot.resolve("archive-current"),Map.of());
            AntResume.restore(archivedWs,attempts,archivedId,Map.of("docs/archive.md",digestText("new new")));
            require(archivedWs.read("docs/archive.md",1,10).get("text").equals("new new"));
            try{AntResume.fromArchive(archived,Map.of("docs/archive.md",digestText("wrong")));throw new AssertionError("Wrong pin accepted");}
            catch(java.io.IOException expected){}
            require(AntColony.retryable("blocked")&&AntColony.retryable("candidate")&&!AntColony.retryable("applied")&&!AntColony.retryable("passed"));
            require(AntColony.blocker(Map.of("status","failed","report",Map.of("message","Compiler missing"))).equals("Compiler missing"));
            require(AntInference.cost(Map.of("usage",Map.of("cost",.001)))==1000L);
            require(AntInference.cost(Map.of("usage",Map.of()))==null);
            require(AntInference.archivedCost(Map.of("raw","{\"usage\":{\"cost\":0.00125}}"))==1250L);
            require(AntInference.archivedCost(Map.of("raw","not JSON"))==null);
            require(AntInference.archivedCost(Map.of("response",Map.of("usage",Map.of("cost",.002))))==2000L);
            // No network calls. A stale reservation can be settled from the
            // saved raw response, while unpriced new requests consume allowance.
            Path billRoot=root.resolve("billing-fixture");Files.createDirectories(billRoot);
            Files.writeString(billRoot.resolve("openrouter.key"),"fixture-key");
            Path ledger=billRoot.resolve(".worker-ants/native"),calls=ledger.resolve("calls");
            String recoveredId="00000000-0000-0000-0000-000000000004",unknownId="00000000-0000-0000-0000-000000000005";
            json(calls.resolve(recoveredId+".json"),Map.of("id",recoveredId,"state","pending"));
            json(calls.resolve(unknownId+".json"),Map.of("id",unknownId,"state","unknown"));
            AntInference.append(billRoot.resolve("telemetry/conversations/native-fixture.jsonl"),Map.of("event","response","request_id",recoveredId,"raw","{\"usage\":{\"cost\":0.00125}}"));
            var bill=new AntInference(billRoot,ledger,AntInference.DEFAULT_MODEL,.025);
            require(num(bill.metrics().get("reconciled"))==1&&num(bill.metrics().get("prior_unknown"))==1);
            require(bill.available());
            require("known".equals(readJson(calls.resolve(recoveredId+".json")).get("state")));
            String firstCall=bill.reserve("fixture");bill.settle(firstCall,null);
            require(num(bill.metrics().get("estimated"))==AntInference.RESERVE&&bill.available());
            String secondCall=bill.reserve("fixture");bill.settle(secondCall,null);
            require(!bill.available()&&num(bill.metrics().get("unknown"))==2);
            // Request count is telemetry, not a second authorization ceiling.
            // Synthetic settled requests only: no network or real provider cost.
            var many=new AntInference(billRoot,ledger,AntInference.DEFAULT_MODEL,.05);
            for(int i=0;i<160;i++){
                require(many.available());
                String id=many.reserve("request-count-fixture");many.settle(id,100L);
            }
            require(num(many.metrics().get("calls"))==160&&num(many.metrics().get("spent"))==16000&&many.available());
            // Keep the exact reservation and spending guard after >128 calls.
            while(many.available()){String id=many.reserve("request-count-fixture");many.settle(id,1000L);}
            require(num(many.metrics().get("spent"))+AntInference.RESERVE>50000);
            try{many.reserve("request-count-fixture");throw new AssertionError("Budget guard bypassed");}
            catch(java.io.IOException expected){require(expected.getMessage().contains("allowance exhausted"));}
            // Lifecycle regression: close before a queued start, and close
            // immediately after starting a zero-inference supervisor.
            Path life=root.resolve("lifecycle");Files.createDirectories(life);
            git(life,"init","-q");
            Files.createDirectories(life.resolve("docs"));Files.createDirectories(life.resolve("jobs"));
            Files.writeString(life.resolve("docs/PLAYGROUND-PLAN.md"),"# Fixture\n");
            json(life.resolve("jobs/board.json"),Map.of("schema",1,"jobs",List.of()));
            git(life,"add",".");git(life,"-c","user.name=Fixture","-c","user.email=fixture@example.invalid","commit","-qm","fixture");
            AntColony closed=new AntColony(life,e->{},(op,ok)->{});
            closed.requestClose();
            try{closed.start(1,AntColony.DEFAULT_MODEL,0,false,"");throw new AssertionError("Closed colony restarted");}
            catch(IllegalStateException expected){}
            require(!closed.isRunning());
            AntColony draining=new AntColony(life,e->{},(op,ok)->{});
            draining.start(1,AntColony.DEFAULT_MODEL,0,false,"");
            draining.requestClose();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while(draining.isRunning()&&System.nanoTime()<deadline)Thread.sleep(20);
            require(!draining.isRunning());
            Path persistent=root.resolve("persistent");Files.createDirectories(persistent);
            git(persistent,"init","-q");
            Files.createDirectories(persistent.resolve("docs"));Files.writeString(persistent.resolve("docs/base.md"),"original");
            git(persistent,"add",".");git(persistent,"-c","user.name=Fixture","-c","user.email=fixture@example.invalid","commit","-qm","fixture");
            String prevRev=revision(persistent);
            Files.writeString(persistent.resolve("docs/base.md"),"local edit");
            Files.writeString(persistent.resolve("docs/other.md"),"delivered by another ant");
            AntWorkspace first=AntWorkspace.live(persistent,prevRev,List.of("docs"),root.resolve("slice-one"));
            require(first.read("docs/other.md",1,10).get("text").equals("delivered by another ant"));
            first.actions(List.of(Map.of("op","replace","path","docs/base.md","old","local edit","new","worker edit")),false);
            first.save();
            AntWorkingMemory persisted=new AntWorkingMemory("system",Map.of("job","fixture"));
            persisted.note("existing decision");persisted.record(Map.of("tool","read"),Map.of("text","previous observation"));
            AntContinuation.checkpoint(first.folder,persisted,Map.of("text","latest"));
            AntWorkspace second=AntWorkspace.live(persistent,prevRev,List.of("docs"),root.resolve("slice-two"));
            require(AntContinuation.restore(second,first.folder)==1);
            require(second.read("docs/base.md",1,10).get("text").equals("worker edit"));
            AntWorkingMemory restoredMemory=new AntWorkingMemory("system",Map.of("job","fixture"));
            restoredMemory.restore(AntContinuation.memory(first.folder));
            require(restoredMemory.messages(1,4,Map.of(),Map.of()).stream().anyMatch(x->x.get("content").contains("previous observation")));
            require(second.apply()==1&&Files.readString(persistent.resolve("docs/base.md")).equals("worker edit"));
            AntWorkspace third=AntWorkspace.live(persistent,prevRev,List.of("docs"),root.resolve("slice-three"));
            require(AntContinuation.restore(third,first.folder)==0);
            Files.writeString(persistent.resolve("docs/base.md"),"human conflict");
            AntWorkspace conflict=AntWorkspace.live(persistent,prevRev,List.of("docs"),root.resolve("slice-conflict"));
            try{AntContinuation.restore(conflict,first.folder);throw new AssertionError("Overwrote conflict");}
            catch(java.io.IOException expected){}
            require(Files.readString(persistent.resolve("docs/base.md")).equals("human conflict"));
            require(AntContinuation.unfinished("sleeping")&&AntContinuation.unfinished("yielded"));
            Path chain=root.resolve("chain"),oldSlice=chain.resolve("00000000-0000-0000-0000-000000000010"),newSlice=chain.resolve("00000000-0000-0000-0000-000000000011");
            Files.createDirectories(oldSlice);Files.createDirectories(newSlice);
            AntContinuation.checkpoint(oldSlice,persisted,Map.of("text","latest"));
            json(newSlice.resolve("continuation.json"),Map.of("previous_attempt",oldSlice.getFileName().toString()));
            require(AntContinuation.latest(chain,newSlice.getFileName().toString()).equals(oldSlice));
            require(persisted.markNew("fixture",Map.of("text","same")));
            AntWorkingMemory nextMemory=new AntWorkingMemory("system",Map.of());
            nextMemory.restore(persisted.checkpoint(Map.of()));
            require(!nextMemory.markNew("fixture",Map.of("text","same")));
            Path log=root.resolve("telemetry/conversations/test.jsonl");
            AntInference.append(log,Map.of("event","response","raw","{\"reasoning\":\"retained\"}"));
            require(Files.readString(log).contains("retained"));
        }finally{removeTree(root);}
        System.out.println("NativeAntTest passed");
    }
}
