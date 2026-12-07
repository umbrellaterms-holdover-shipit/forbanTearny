package capabilities;

import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Reuse exact previously paid creations, pinned by the planner to verified bytes.
 * No arbitrary old changes, deletions, overwrite, network or execution. */
final class AntResume {
    private AntResume(){}
    static final int ARCHIVE_CAP=32*1024*1024;
    static boolean attemptId(String s){return s!=null&&s.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    static void restore(AntWorkspace ws,Path attempts,String attempt,Map<?,?> expected)throws Exception{
        if(!attemptId(attempt)||expected.isEmpty()||expected.size()>MAX_ACTIONS)throw new IllegalArgumentException("Invalid resume instruction");
        for(var e:expected.entrySet()){
            String name=ws.check(text(e.getKey()),true),hash=text(e.getValue());
            if(!hash.matches("[0-9a-f]{64}")||ws.current(name)!=null||working(path(ws.root,name))!=null)
                throw new java.io.IOException("Invalid pinned creation or checkout target exists: "+name);
        }
        Map<String,String> content;
        try{content=fromSaved(attempts,attempt,expected);}
        catch(java.io.IOException|IllegalArgumentException ex){
            // The exact same bytes can be recovered from paid successful tool
            // records, even if the old workspace was cleaned up. No inference.
            Path archive=ws.root.resolve("telemetry/conversations/native-"+attempt+".jsonl");
            try{content=fromArchive(archive,expected);}
            catch(Exception failure){
                failure.addSuppressed(ex);
                throw new java.io.IOException("Recovery unavailable for "+attempt+": "+failure.getMessage(),failure);
            }
        }
        List<Object> actions=new ArrayList<>();
        for(var e:content.entrySet())actions.add(Map.of("op","create","path",e.getKey(),"text",e.getValue()));
        ws.actions(actions,true);ws.save();
    }
    static Map<String,String> fromSaved(Path attempts,String attempt,Map<?,?> expected)throws Exception{
        Path prior=attempts.resolve(attempt);
        if(Files.isSymbolicLink(prior)||!Files.isDirectory(prior,LinkOption.NOFOLLOW_LINKS)||
            !prior.toRealPath().startsWith(attempts.toRealPath()))throw new java.io.IOException("Saved attempt not found locally");
        List<?> rows=list(readJson(prior.resolve("manifest.json")).get("files"));
        Map<String,Map<?,?>> entries=new HashMap<>();
        for(Object item:rows){Map<?,?> row=map(item);entries.put(text(row,"path"),row);}
        Map<String,String> content=new LinkedHashMap<>();
        for(var e:expected.entrySet()){
            String name=safe(text(e.getKey())),hash=text(e.getValue());Map<?,?> row=entries.get(name);
            if(row==null||row.get("before")!=null||!hash.equals(row.get("after")))
                throw new java.io.IOException("Prior manifest does not match pinned creation: "+name);
            Path source=prior.resolve("after").resolve(name);
            if(!source.toRealPath().startsWith(prior.toRealPath())||Files.isSymbolicLink(source))
                throw new java.io.IOException("Unsafe saved source");
            byte[] data=bounded(source,MAX_FILE);
            if(!hash.equals(sha(data)))throw new java.io.IOException("Saved candidate hash mismatch: "+name);
            content.put(name,utf8(data));
        }
        return content;
    }
    static Map<String,String> fromArchive(Path archive,Map<?,?> expected)throws Exception{
        // Replay only recorded successful create/replace operations on the exact
        // planner-pinned new files, entirely in memory. Ignore turn_result
        // duplicates and raw model replies. No arbitrary commands or writes.
        if(!Files.isRegularFile(archive,LinkOption.NOFOLLOW_LINKS)||Files.size(archive)>ARCHIVE_CAP)
            throw new java.io.IOException("Conversation archive missing or oversized");
        String log=utf8(bounded(archive,ARCHIVE_CAP));
        Map<String,String> sources=new LinkedHashMap<>();
        int edits=0;
        for(String line:log.split("\\R")){
            if(line.isBlank())continue;
            Map<?,?> event;
            try{event=map(shared.Json.read(line));}catch(IllegalArgumentException ex){continue;}
            if(!"tool_result".equals(event.get("event"))||!(event.get("command") instanceof Map<?,?> command)||
                !"actions".equals(command.get("tool"))||!(event.get("result") instanceof Map<?,?> result)||
                result.containsKey("error")||!(result.get("count") instanceof Number))continue;
            List<?> actions=list(command.get("actions"));
            for(Object obj:actions){
                if(++edits>512)throw new java.io.IOException("Archive edit limit");
                Map<?,?> action=map(obj);String name=safe(text(action,"path"));
                if(!expected.containsKey(name))throw new java.io.IOException("Archive includes unpinned edit: "+name);
                String op=text(action,"op"),before=sources.get(name),after;
                if(op.equals("create")){
                    if(before!=null)throw new java.io.IOException("Duplicate archived creation");
                    after=text(action,"text");
                }else if(op.equals("replace")||op.equals("replace-all")){
                    if(before==null||!digestText(before).equals(action.get("sha256")))throw new java.io.IOException("Archived edit precondition mismatch");
                    String old=text(action,"old"),replacement=text(action,"new");
                    int count=occurrences(before,old);
                    long required=op.equals("replace")?1:num(action.get("expected"));
                    if(required<1||required>10000||count!=required||
                        (long)before.length()+required*((long)replacement.length()-old.length())>MAX_FILE)
                        throw new java.io.IOException("Archived replacement count/size mismatch");
                    after=before.replace(old,replacement);
                }else throw new java.io.IOException("Unsupported archived mutation");
                if(after.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>MAX_FILE)throw new java.io.IOException("Archived source too large");
                sources.put(name,after);
            }
        }
        if(!sources.keySet().equals(expected.keySet()))throw new java.io.IOException("Incomplete archived creations");
        for(var e:sources.entrySet())if(!digestText(e.getValue()).equals(expected.get(e.getKey())))
            throw new java.io.IOException("Archived final hash mismatch: "+e.getKey());
        return sources;
    }

    static List<String> missing(AntWorkspace ws,List<String> required)throws Exception{
        Set<String> staged=new HashSet<>();
        for(var row:ws.manifest())if(row.get("after")!=null)staged.add(text(row,"path"));
        List<String> missing=new ArrayList<>();
        for(String name:required){
            byte[] data=ws.current(name);
            if(!staged.contains(name)||data==null||data.length==0){missing.add(name);continue;}
            if(name.startsWith("java/tests/")&&!utf8(data).matches("(?s).*\\bstatic\\s+void\\s+main\\s*\\(.*"))
                missing.add(name+" (standalone main required; no JUnit)");
        }
        return missing;
    }
}
