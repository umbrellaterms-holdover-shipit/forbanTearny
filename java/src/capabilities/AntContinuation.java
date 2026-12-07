package capabilities;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Durable objective continuation, with file-level preconditions and immutable attempt history. */
final class AntContinuation {
    private AntContinuation(){}
    static boolean complete(String state){return Set.of("applied","passed","reported","already-present").contains(state);}
    static boolean unfinished(String state){return Set.of("blocked","failed","interrupted","candidate","sleeping","yielded").contains(state);}
    static Path prior(Path attempts,String id)throws IOException{
        if(!AntResume.attemptId(id))throw new IOException("Invalid prior attempt");
        Path p=attempts.resolve(id);
        if(Files.isSymbolicLink(p)||!Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)||!p.toRealPath().startsWith(attempts.toRealPath()))
            throw new IOException("Previous attempt directory missing");
        return p;
    }
    static Path latest(Path attempts,String id)throws IOException{
        Set<String> seen=new HashSet<>();
        while(!id.isBlank()){
            if(!seen.add(id)||seen.size()>128)throw new IOException("Continuation cycle or depth");
            Path p=prior(attempts,id);
            if(Files.isRegularFile(p.resolve("manifest.json"),LinkOption.NOFOLLOW_LINKS)||
                Files.isRegularFile(p.resolve("working-memory.json"),LinkOption.NOFOLLOW_LINKS)||
                Files.isRegularFile(p.resolve(AntNativeHistory.FILE),LinkOption.NOFOLLOW_LINKS))return p;
            Path link=p.resolve("continuation.json");
            if(!Files.isRegularFile(link,LinkOption.NOFOLLOW_LINKS))return p;
            id=text(readJson(link),"previous_attempt");
        }
        return null;
    }
    static byte[] saved(Path p,String sub,String name,Object hash)throws IOException{
        if(hash==null)return null;
        Path file=p.resolve(sub).resolve(name);
        if(!file.toRealPath().startsWith(p.toRealPath())||Files.isSymbolicLink(file))throw new IOException("Unsafe checkpoint");
        byte[] bytes=bounded(file,MAX_FILE);
        if(!Objects.equals(sha(bytes),hash))throw new IOException("Checkpoint hash mismatch: "+name);
        return bytes;
    }
    static int restore(AntWorkspace ws,Path prior)throws Exception{
        AntNativeHistory.carry(prior,ws.folder);
        Path manifest=prior.resolve("manifest.json");
        if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)){
            Path memory=prior.resolve("working-memory.json");
            if(Files.isRegularFile(memory,LinkOption.NOFOLLOW_LINKS))atomic(ws.folder.resolve("working-memory.json"),bounded(memory,4*1024*1024));
            return 0;
        }
        List<?> rows=list(readJson(manifest).get("files"));if(rows.size()>MAX_ACTIONS)throw new IOException("Checkpoint limit");
        Map<String,byte[]> pending=new LinkedHashMap<>();
        for(Object item:rows){
            var row=map(item);String name=ws.check(text(row,"path"),true);
            byte[] before=saved(prior,"before",name,row.get("before")),after=saved(prior,"after",name,row.get("after"));
            byte[] current=ws.original(name);
            if(Arrays.equals(normalize(current),normalize(after)))continue; // already delivered
            if(!Arrays.equals(normalize(current),normalize(before)))throw new IOException("Checkpoint conflicts with current source: "+name);
            pending.put(name,after);
        }
        ws.changes.putAll(pending);ws.save();
        Path memory=prior.resolve("working-memory.json");
        if(Files.isRegularFile(memory,LinkOption.NOFOLLOW_LINKS))atomic(ws.folder.resolve("working-memory.json"),bounded(memory,4*1024*1024));
        return pending.size();
    }
    static void checkpoint(Path folder,AntWorkingMemory memory,Object recent)throws IOException{
        json(folder.resolve("working-memory.json"),memory.checkpoint(recent));
    }
    static Map<?,?> memory(Path prior)throws IOException{
        Path p=prior.resolve("working-memory.json");
        return Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)?readJson(p):Map.of();
    }
    static List<String> missing(AntWorkspace ws,List<String> required)throws Exception{
        List<String> missing=new ArrayList<>();
        for(String p:required){byte[] b=ws.current(p);
            if(b==null||b.length==0||p.startsWith("java/tests/")&&!utf8(b).matches("(?s).*\\bstatic\\s+void\\s+main\\s*\\(.*"))missing.add(p);}
        return missing;
    }
    static List<String> missing(AntWorkspace ws,List<String> required,List<String> mustChange)throws Exception{
        Set<String> missing=new LinkedHashSet<>(missing(ws,required));
        for(String p:mustChange)if(!ws.changes.containsKey(p)||Arrays.equals(normalize(ws.original(p)),normalize(ws.current(p))))missing.add(p);
        return List.copyOf(missing);
    }
    static boolean present(AntWorkspace ws,List<String> required)throws Exception{return !required.isEmpty()&&missing(ws,required).isEmpty();}
}
