package capabilities;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class AntSiblingSourcesTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void denied(Throwing action)throws Exception{
        try{action.run();}catch(IllegalArgumentException|java.io.IOException expected){return;}
        throw new AssertionError("Expected rejection");
    }
    interface Throwing{void run()throws Exception;}
    static void init(Path root)throws Exception{
        Files.createDirectories(root);
        AntWorkspace.git(root,"init","-q");
        AntWorkspace.git(root,"config","user.email","fixture@example.invalid");
        AntWorkspace.git(root,"config","user.name","Fixture");
    }
    static void write(Path root,String path,String value)throws Exception{
        Path p=root.resolve(path);Files.createDirectories(p.getParent());Files.writeString(p,value,StandardCharsets.UTF_8);
    }
    static void commit(Path root)throws Exception{
        AntWorkspace.git(root,"add","--all");AntWorkspace.git(root,"commit","-qm","fixture");
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("ant-siblings-test-");
        try{
            Path dest=base.resolve("forbanTearny"),source=base.resolve("Ganglion");
            init(dest);init(source);
            String a="package capabilities; public final class Example {}\n";
            write(source,"src/Example.java",a);
            write(source,"src/Credentials.java","excluded fixture");
            write(source,"src/vault/Hidden.java","excluded fixture");
            write(source,"assets/NotSource.java","excluded fixture");
            write(dest,"java/src/capabilities/Duplicate.java",a);
            commit(source);commit(dest);
            String revision=AntSiblingSources.head(source),destRevision=AntSiblingSources.head(dest);
            var rows=AntSiblingSources.entries(source,revision);
            check(rows.size()==1&&rows.get(0).path().equals("src/Example.java"),"source filter");
            String blob=rows.get(0).blob();
            check(!AntSiblingSources.eligible("src/../Example.java"),"traversal denied");
            denied(()->AntSiblingSources.sibling(dest,"Other"));
            denied(()->AntSiblingSources.objectId("HEAD"));
            write(source,"src/Example.java","uncommitted edit");
            write(source,"src/Untracked.java","untracked");
            Path attempt=base.resolve("inventory");Files.createDirectory(attempt);
            var report=AntSiblingSources.inventory(dest,attempt,Map.of("sibling","Ganglion"));
            check(report.get("source_count").equals(1)&&report.get("exact_duplicate_count").equals(1),"committed inventory and duplicate detection");
            check(Files.isRegularFile(attempt.resolve("sibling-inventory.json")),"inventory exists");
            String target="java/src/capabilities/Example.java";
            AntWorkspace ws=AntWorkspace.live(dest,destRevision,List.of(target),base.resolve("attempt"));
            Map<String,Object> pin=Map.of("repository","Ganglion","revision",revision,"path","src/Example.java","blob",blob,"destination",target);
            var actions=AntSiblingSources.importActions(dest,ws,Map.of("sibling_imports",List.of(pin)));
            check(actions.size()==1&&a.equals(actions.get(0).get("text")),"exact committed blob, not working tree");
            ws.actions(actions,true);
            check(Arrays.equals(ws.current(target),a.getBytes(StandardCharsets.UTF_8)),"guarded stage");
            check(AntSiblingSources.importActions(dest,ws,Map.of("sibling_imports",List.of(pin))).isEmpty(),"idempotent matching content");
            Map<String,Object> bad=new HashMap<>(pin);bad.put("blob","0".repeat(40));
            denied(()->AntSiblingSources.importActions(dest,ws,Map.of("sibling_imports",List.of(bad))));
            bad.put("blob",blob);bad.put("destination","java/src/capabilities/Unscoped.java");
            denied(()->AntSiblingSources.importActions(dest,ws,Map.of("sibling_imports",List.of(bad))));
            check(Files.readString(source.resolve("src/Example.java")).equals("uncommitted edit"),"sibling unchanged");
            check(!Files.exists(dest.resolve(target)),"no implicit apply");
            System.out.println("AntSiblingSourcesTest passed");
        }finally{
            try(var paths=Files.walk(base)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
    }
}
