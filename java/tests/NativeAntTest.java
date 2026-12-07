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
            require(AntInference.cost(Map.of("usage",Map.of("cost",.001)))==1000L);
            require(AntInference.cost(Map.of("usage",Map.of()))==null);
            Path log=root.resolve("telemetry/conversations/test.jsonl");
            AntInference.append(log,Map.of("event","response","raw","{\"reasoning\":\"retained\"}"));
            require(Files.readString(log).contains("retained"));
        }finally{removeTree(root);}
        System.out.println("NativeAntTest passed");
    }
}
