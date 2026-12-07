import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;
import shared.Json;

public final class NativeCorpusTest{
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    static void zip(Path path,String name,Object data)throws Exception{
        try(ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(path))){
            out.putNextEntry(new ZipEntry(name));out.write(Json.write(data).getBytes(StandardCharsets.UTF_8));out.closeEntry();
        }
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("native-corpus-test");
        try{
            Path root=Files.createDirectory(temp.resolve("texts")),db=temp.resolve("index");
            Path note=root.resolve("note.md");
            Files.writeString(note,"River water flows toward the ocean.");
            Files.writeString(root.resolve("secrets.txt"),"excluded marker");
            var repo=new NativeCorpus(db);
            repo.scan(root,m->{},()->false);
            check(repo.stats().get("files").equals(1),"source count");
            var hit=repo.search("\"river water\"",10).get(0);
            check(repo.passage(hit.get("id")).get("body").equals("River water flows toward the ocean."),"phrase and passage");
            check(repo.search("ocean river",10).size()==1,"AND");
            check(repo.search("\"ocean river\"",10).isEmpty(),"phrase order");
            check(repo.search("marker",10).isEmpty(),"secret exclusion");
            check(repo.words("river",32).contains("river"),"shared vocabulary");
            var reopened=new NativeCorpus(db);
            check(reopened.search("ocean",10).size()==1,"persistence");
            Files.writeString(note,"A completely different garden.");
            repo.scan(root,m->{},()->false);
            check(repo.search("river",10).isEmpty()&&repo.search("garden",10).size()==1,"replacement");
            Path chat=root.resolve("chatgpt.zip");
            var visible=Map.of("author",Map.of("role","user"),"content",Map.of("content_type","text","parts",List.of("A turquoise wave.")));
            var hidden=Map.of("author",Map.of("role","assistant"),"metadata",Map.of("is_visually_hidden_from_conversation",true),"content",Map.of("parts",List.of("hidden marker")));
            zip(chat,"nested/conversations-000.json",List.of(Map.of("id","c1","title","Ocean diary","mapping",Map.of("m1",Map.of("message",visible),"m2",Map.of("message",hidden)))));
            Path claude=root.resolve("claude.zip");
            zip(claude,"conversations.json",List.of(Map.of("uuid","c2","name","Orchard diary","chat_messages",List.of(
                Map.of("uuid","m1","sender","human","text","A jasmine garden."),
                Map.of("uuid","m2","sender","assistant","content",List.of(Map.of("type","thinking","thinking","secret marker"),Map.of("type","text","text","A blooming orchard.")))))));
            repo.scan(root,m->{},()->false);
            check(repo.search("turquoise",10).get(0).get("locator").toString().contains("Ocean diary"),"ChatGPT provenance");
            check(repo.search("orchard",10).size()==1,"Claude text");
            check(repo.search("marker",10).isEmpty(),"hidden blocks");
            var stats=repo.forget(root.toRealPath().toString());
            check(stats.get("files").equals(0)&&Files.exists(note),"forget preserves originals");
        }finally{try(var paths=Files.walk(temp)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("Native corpus tests passed");
    }
}
