package capabilities;

import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Reuse exact previously paid creations, pinned by the planner to verified bytes.
 * No arbitrary old changes, deletions, overwrite, network or execution. */
final class AntResume {
    private AntResume(){}
    static void restore(AntWorkspace ws,Path attempts,String attempt,Map<?,?> expected)throws Exception{
        if(!attempt.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||
            expected.isEmpty()||expected.size()>MAX_ACTIONS)throw new IllegalArgumentException("Invalid resume instruction");
        Path prior=attempts.resolve(attempt);
        if(Files.isSymbolicLink(prior)||!Files.isDirectory(prior,LinkOption.NOFOLLOW_LINKS)||
            !prior.toRealPath().startsWith(attempts.toRealPath()))throw new java.io.IOException("Saved attempt not found locally");
        List<?> rows=list(readJson(prior.resolve("manifest.json")).get("files"));
        Map<String,Map<?,?>> entries=new HashMap<>();
        for(Object item:rows){Map<?,?> row=map(item);entries.put(text(row,"path"),row);}
        List<Object> actions=new ArrayList<>();
        for(var e:expected.entrySet()){
            String name=ws.check(text(e.getKey()),true),hash=text(e.getValue());Map<?,?> row=entries.get(name);
            if(!hash.matches("[0-9a-f]{64}")||row==null||row.get("before")!=null||!hash.equals(row.get("after")))
                throw new java.io.IOException("Prior manifest does not match pinned creation: "+name);
            Path source=prior.resolve("after").resolve(name);
            if(!source.toRealPath().startsWith(prior.toRealPath())||Files.isSymbolicLink(source))
                throw new java.io.IOException("Unsafe saved source");
            byte[] data=bounded(source,MAX_FILE);
            if(!hash.equals(sha(data))||ws.current(name)!=null||working(path(ws.root,name))!=null)
                throw new java.io.IOException("Saved candidate changed or checkout target exists: "+name);
            actions.add(Map.of("op","create","path",name,"text",utf8(data)));
        }
        ws.actions(actions,true);ws.save();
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
