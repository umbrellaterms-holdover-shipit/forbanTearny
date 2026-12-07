package chatterbox;

import java.util.*;
import java.io.IOException;
import static chatterbox.Json.*;

/** Bounded immutable catalog projection; cache manifests are hints until playback verifies bytes. */
final class ListenCatalog {
    static final int LIMIT=5000,MAX_TEXT_CHARS=2_000_000;
    record Row(Map<String,Object> data,VoiceArtifact voice){
        Row{data=Map.copyOf(data);}
        String id(){return s(data,"id");}
        String text(){return s(data,"question");}
        String note(){return s(data,"note");}
    }
    record Snapshot(List<Row> rows,int total,boolean truncated){
        Snapshot{rows=List.copyOf(rows);}
        List<Row> matching(FieldFilter filter,String profile){
            return rows.stream().filter(r->filter.matches(r.data())&&r.voice()!=null&&
                (profile.isEmpty()||profile.equals(r.voice().profile()))).toList();
        }
    }
    static Snapshot project(List<Map<String,Object>> rows,int total,List<VoiceArtifact> artifacts,String recipe,String profile)throws IOException{
        if(rows.size()>LIMIT||total<rows.size())throw new IOException("Invalid Listen catalog bounds");
        var available=new HashMap<String,VoiceArtifact>();
        for(var a:artifacts)if(a.recipe().equals(recipe)&&(profile.isEmpty()||profile.equals(a.profile())))
            available.putIfAbsent(a.textHash(),a);
        var ids=new HashSet<String>();var result=new ArrayList<Row>();long chars=0;
        for(var row:rows){
            String id=s(row,"id"),text=s(row,"question"),note=s(row,"note");
            try{if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();}
            catch(RuntimeException ex){throw new IOException("Invalid Listen question identity",ex);}
            if(!ids.add(id)||!b(row,"enabled")||text.isBlank()||!s(row,"revision").matches("[0-9a-f]{64}"))
                throw new IOException("Invalid Listen catalog row");
            chars+=text.length()+note.length();
            if(chars>MAX_TEXT_CHARS)throw new IOException("Listen catalog text limit exceeded");
            result.add(new Row(row,available.get(PortableHost.sha256(text))));
        }
        result.sort(Comparator.comparing(Row::id));
        return new Snapshot(result,total,result.size()<total);
    }
}
