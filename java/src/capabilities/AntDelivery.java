package capabilities;

import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Local delivery evidence, never sent to inference or public usage telemetry. */
final class AntDelivery {
    private AntDelivery(){}
    static Map<String,Object> inspect(Path root,Path attempts,Map<?,?> receipt){
        String state=String.valueOf(receipt.get("status"));
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("staged",0);out.put("matching_checkout",0);out.put("paths",List.of());
        Object id=receipt.get("attempt");
        if(!(id instanceof String s)||!s.matches("[0-9a-f-]{36}"))return out;
        Path folder=attempts.resolve(s);
        try{
            Path manifest=folder.resolve("manifest.json");
            if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS))return out;
            List<?> rows=list(readJson(manifest).get("files"));
            if(rows.size()>MAX_ACTIONS)throw new IllegalArgumentException("Manifest limit");
            List<Object> details=new ArrayList<>();int matching=0;
            for(Object item:rows){
                Map<?,?> row=map(item);String name=safe(text(row,"path"));
                byte[] current=working(path(root,name));
                boolean same=Objects.equals(sha(current),row.get("after"));
                // Git on Windows may normalize newline style during checkout.
                if(!same&&current!=null&&row.get("after")!=null){
                    byte[] staged=bounded(folder.resolve("after").resolve(name),MAX_FILE);
                    same=Arrays.equals(normalize(current),normalize(staged));
                }
                if(same)matching++;
                details.add(Map.of("path",name,"matches_checkout",same));
            }
            out.put("staged",rows.size());out.put("matching_checkout",matching);out.put("paths",details);
            out.put("attempt",s);
            out.put("delivery",rows.isEmpty()?"No changed files":matching==rows.size()?
                ("applied".equals(state)?"Applied; checkout matches":"Checkout matches candidate; application not established"):
                ("applied".equals(state)?"Applied receipt; checkout subsequently differs":"Candidate not fully in checkout"));
        }catch(Exception ex){out.put("delivery","Cannot inspect saved candidate: "+ex.getClass().getSimpleName());}
        return out;
    }
}
