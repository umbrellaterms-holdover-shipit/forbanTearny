package chatterbox;
import capabilities.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.io.IOException;

public final class OxygenKnowledgeTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("oxygen-knowledge-");
        try{
            Path root=Files.createDirectory(temp.resolve("vault")),profile=temp.resolve("profile");
            String raw="# Garden\r\nRiver water flows. Café 🌱.\r\n";
            Files.writeString(root.resolve("garden.md"),raw);
            String other="River stone. Water garden.";
            Files.writeString(root.resolve("stone.md"),other);
            try(var runtime=JvmOxygenHost.open(new OxygenConfig(root,profile,Map.of("mock",true)));
                var http=new OxygenHttp(runtime,0,"a".repeat(64))){
                Path config=temp.resolve("oxygen.json"),sessions=Files.createDirectory(temp.resolve("sessions")),dir=Files.createDirectory(sessions.resolve("oxygen-test"));
                Files.writeString(config,shared.Json.write(Map.of("vault",root.toString(),"profile",profile.toString())));
                Files.writeString(profile.resolve("oxygen-api.key"),"a".repeat(64));
                var process=ProcessHandle.current();
                Files.writeString(dir.resolve("ready.json"),shared.Json.write(Map.of("version",1,"pid",process.pid(),"port",http.port(),"instance",http.instance(),
                    "config",config.toRealPath().toString(),"started",process.info().startInstant().orElseThrow().toString())));
                var discovered=OxygenKnowledge.discover(sessions);
                check(discovered.size()==1,"actual session discovery");
                var backend=OxygenKnowledge.connect(discovered.get(0),()->false);
                var hits=backend.search("river",20,()->false);
                check(hits.size()==2,"actual Oxygen HTTP index search");
                var hit=hits.stream().filter(h->h.get("path").equals("garden.md")).findFirst().orElseThrow();
                check(hit.get("path").equals("garden.md")&&hit.get("vault_id").equals(backend.vaultId()),"source identity");
                check(TextIdentity.matches(raw,(String)hit.get("revisionDigest"),(Integer)hit.get("start"),(Integer)hit.get("end"),(Integer)hit.get("total"),(String)hit.get("body")),"exact evidence");
                check(PassageMaterial.fromMap(hit).originalText().equals(hit.get("body")),"portable material");
                check(CorpusExploration.neighborhood(backend,List.of("river"),20).size()==2,"existing experiment can use live index");
                byte[] genome={1,3,5,7};
                var thought=ThoughtExploration.explore(backend,genome,"river",20);
                check(!thought.isExhausted()&&!thought.sourceA().equals(thought.sourceB()),"real Oxygen thought parents");
                for(var fragment:List.of(thought.fragmentA(),thought.fragmentB())){
                    String original=fragment.source().endsWith("garden.md")?raw:other;
                    check(original.contains(fragment.originalText())&&!fragment.originalText().isBlank()&&TextIdentity.sha256(original).equals(fragment.revisionDigest()),"exact thought parent and revision");
                }
                var resolved=backend.read(hit,()->false);
                check(resolved.get("text").equals(hit.get("body"))&&resolved.get("start").equals(hit.get("start")),"exact reading snapshot");
                var wrong=new LinkedHashMap<>(hit);wrong.put("vault_id",UUID.randomUUID().toString());
                try{backend.read(wrong,()->false);throw new AssertionError("Wrong vault passage accepted");}catch(IOException expected){}
                check(backend.search("",20,()->false).isEmpty(),"blank query");
                try{backend.search("river",20,()->true);throw new AssertionError("Cancellation ignored");}catch(CancellationException expected){}
                try{OxygenKnowledge.connect(http.port(),"b".repeat(64),http.instance(),()->false);throw new AssertionError("Wrong credential accepted");}catch(IOException expected){}
                try{OxygenKnowledge.connect(http.port(),"a".repeat(64),UUID.randomUUID().toString(),()->false);throw new AssertionError("Wrong instance accepted");}catch(IOException expected){}
                check(Files.readString(root.resolve("garden.md")).equals(raw),"authoritative note unchanged");
            }
        }finally{try(var walk=Files.walk(temp)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("OxygenKnowledgeTest passed");
    }
}
