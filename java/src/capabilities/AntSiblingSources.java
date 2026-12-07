package capabilities;

import shared.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Read-only discovery of the three explicitly authorized sibling repositories.
 * Imports use reviewed immutable Git blobs, never a working-tree file or a network fetch. */
public final class AntSiblingSources {
    private static final Set<String> REPOS=Set.of("Ganglion","MaritimeAge","Chatterbox");
    private static final List<String> ROOTS=List.of("src/","java/src/","java/tests/","tests/","app/src/","desktop/src/","core/src/","server/src/","shared/src/","android/src/","web/src/");
    private static final int MAX_ENTRIES=20000;
    record Entry(String path,String blob) {}
    private AntSiblingSources(){}
    static boolean eligible(String path){
        if(path==null||path.length()>240||!path.matches("[A-Za-z0-9_. /-]+")
                ||ROOTS.stream().noneMatch(path::startsWith)
                ||!(path.endsWith(".java")||path.endsWith(".py")))return false;
        for(String p:path.split("/",-1)){
            String low=p.toLowerCase(Locale.ROOT);
            if(p.isEmpty()||p.startsWith(".")||p.endsWith(".")||p.endsWith(" ")
                    ||low.matches(".*(secret|credential|api.?key|password|token.?file|private|vault|telemetry).*"))return false;
        }
        return true;
    }
    static String objectId(String id){
        if(id==null||!id.matches("[0-9a-f]{40}|[0-9a-f]{64}"))throw new IllegalArgumentException("Expected exact Git object ID");
        return id;
    }
    static Path sibling(Path checkout,String name)throws Exception{
        if(!REPOS.contains(name))throw new IllegalArgumentException("Sibling not authorized");
        Path root=checkout.toRealPath(),parent=root.getParent();
        if(parent==null||!root.getFileName().toString().equalsIgnoreCase("forbanTearny"))
            throw new IOException("Expected forbanTearny checkout");
        Path candidate=parent.resolve(name);
        if(!Files.isDirectory(candidate,LinkOption.NOFOLLOW_LINKS)||!candidate.toRealPath().equals(candidate))
            throw new IOException("Sibling unavailable or redirected: "+name);
        Path gitRoot=Path.of(AntWorkspace.utf8(AntWorkspace.git(candidate,"rev-parse","--show-toplevel")).strip()).toRealPath();
        if(!gitRoot.equals(candidate))throw new IOException("Sibling is not a distinct repository");
        return candidate;
    }
    static String head(Path repo)throws Exception{
        return objectId(AntWorkspace.utf8(AntWorkspace.git(repo,"rev-parse","--verify","HEAD^{commit}")).strip());
    }
    static List<Entry> entries(Path repo,String revision)throws Exception{
        objectId(revision);
        String listing=AntWorkspace.utf8(AntWorkspace.git(repo,"ls-tree","-r","-z",revision));
        List<Entry> result=new ArrayList<>();
        for(String row:listing.split("\\x00")){
            int tab=row.indexOf('\t');
            if(tab<0)continue;
            String[] meta=row.substring(0,tab).split(" ");
            String path=row.substring(tab+1);
            if(meta.length!=3||!Set.of("100644","100755").contains(meta[0])
                    ||!meta[1].equals("blob")||!eligible(path))continue;
            result.add(new Entry(path,objectId(meta[2])));
            if(result.size()>MAX_ENTRIES)throw new IOException("Sibling inventory cap");
        }
        return List.copyOf(result);
    }
    static Map<String,Object> inventory(Path checkout,Path attempt,Map<?,?> job)throws Exception{
        String name=AntWorkspace.text(job,"sibling");
        Path repo=sibling(checkout,name);String revision=head(repo);
        List<Entry> source=entries(repo,revision);
        Map<String,List<String>> own=new HashMap<>();
        for(Entry e:entries(checkout,head(checkout)))own.computeIfAbsent(e.blob(),x->new ArrayList<>()).add(e.path());
        List<Map<String,Object>> rows=new ArrayList<>();int duplicates=0;
        for(Entry e:source){
            List<String> matches=own.getOrDefault(e.blob(),List.of());
            if(!matches.isEmpty())duplicates++;
            rows.add(Map.of("path",e.path(),"blob",e.blob(),"exact_matches",matches));
        }
        Path output=attempt.resolve("sibling-inventory.json");
        Files.writeString(output,Json.write(Map.of("repository",name,"revision",revision,"sources",rows)),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        return Map.of("status","passed","check","sibling-inventory","repository",name,"revision",revision,
                "source_count",source.size(),"exact_duplicate_count",duplicates,
                "inventory","sibling-inventory.json");
    }
    /** Make ordinary guarded workspace create actions from explicitly reviewed source pins.
     * The planner must review contents and redistribution rights before adding a pin. */
    static List<Map<String,Object>> importActions(Path checkout,AntWorkspace ws,Map<?,?> job)throws Exception{
        List<?> pins=AntWorkspace.list(job.get("sibling_imports"));
        if(pins.isEmpty()||pins.size()>16)throw new IllegalArgumentException("Import batch size 1–16");
        List<Map<String,Object>> actions=new ArrayList<>();Set<String> destinations=new HashSet<>();
        for(Object raw:pins){
            Map<?,?> pin=AntWorkspace.map(raw);
            String name=AntWorkspace.text(pin,"repository"),revision=objectId(AntWorkspace.text(pin,"revision")),
                    path=AntWorkspace.text(pin,"path"),blob=objectId(AntWorkspace.text(pin,"blob")),
                    target=AntWorkspace.text(pin,"destination");
            if(!eligible(path)||!target.startsWith("java/src/")||!target.endsWith(".java")||!path.endsWith(".java"))
                throw new IllegalArgumentException("Only explicitly reviewed Java source imports");
            ws.check(target,true);
            if(!destinations.add(target))throw new IllegalArgumentException("Duplicate import destination");
            Path repo=sibling(checkout,name);
            if(entries(repo,revision).stream().noneMatch(e->e.path().equals(path)&&e.blob().equals(blob)))
                throw new IOException("Source revision/path/blob pin mismatch");
            byte[] bytes=AntWorkspace.git(repo,"cat-file","blob",blob);
            if(bytes.length>AntWorkspace.MAX_FILE)throw new IOException("Source exceeds workspace cap");
            String content=AntWorkspace.utf8(bytes);
            if(content.startsWith("version https://git-lfs.github.com/spec/v1")||content.indexOf(0)>=0)
                throw new IOException("Not ordinary source");
            byte[] existing=ws.current(target);
            if(existing!=null){
                if(Arrays.equals(existing,bytes))continue;
                throw new IOException("Destination already exists with different content: "+target);
            }
            actions.add(Map.of("op","create","path",target,"text",content));
        }
        return List.copyOf(actions);
    }
}
