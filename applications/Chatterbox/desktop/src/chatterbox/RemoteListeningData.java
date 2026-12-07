package chatterbox;

import java.io.*;
import java.util.*;
import static chatterbox.Json.*;

/** API-only catalog snapshot. Geometry and filtering remain client-side. */
final class RemoteListeningData {
    static final int MAX_QUESTIONS=5000;
    record Catalog(List<Map<String,Object>> rows,int total,boolean truncated){
        Catalog{rows=List.copyOf(rows);}
    }
    static Catalog load(OxygenClient client)throws IOException,InterruptedException{
        var rows=new ArrayList<Map<String,Object>>();String revision="";int total=-1,offset=0;var ids=new HashSet<String>();
        while(offset<MAX_QUESTIONS){
            var q=obj("offset",offset,"limit",Math.min(100,MAX_QUESTIONS-offset));if(offset>0)q.put("revision",revision);
            var page=client.get("/v1/listen/catalog",q);String rev=s(page,"revision");int count=n(page,"total",-1);
            if(!rev.matches("[0-9a-f]{64}")||count<0||total>=0&&(count!=total||!revision.equals(rev)))throw new IOException("Listening catalog changed");
            revision=rev;total=count;
            var items=list(page.get("items"));
            for(Object raw:items){
                var row=map(raw);var audio=map(row.get("speech"));String id=s(row,"id");
                if(!UUID.fromString(id).toString().equals(id)||!ids.add(id)||!b(row,"enabled")||!id.equals(s(audio,"id"))||!s(row,"revision").equals(s(audio,"revision")))
                    throw new IOException("Invalid listening catalog");
                if(b(audio,"ready")&&!s(audio,"cache_key").matches("[0-9a-f]{64}"))throw new IOException("Invalid audio key");
                rows.add(Map.copyOf(row));
            }
            if(rows.size()>Math.min(total,MAX_QUESTIONS))throw new IOException("Catalog page overflow");
            if(page.get("next_offset")==null){if(rows.size()!=total)throw new IOException("Incomplete listening catalog");break;}
            int next=n(page,"next_offset",-1);if(next<=offset||next!=rows.size()||next>=total)throw new IOException("Invalid catalog cursor");offset=next;
        }
        return new Catalog(rows,total,rows.size()<total);
    }
    static List<Map<String,Object>> matching(Catalog catalog,FieldFilter filter){
        return catalog.rows().stream().filter(filter::matches).filter(row->b(map(row.get("speech")),"ready")).toList();
    }
    static double gain(double distance,double volume){return Math.max(0,Math.min(1,volume))*.118*Math.max(0,1-distance/FieldGeometry.HEAR_RADIUS);}
    static double pan(double dx){return Math.max(-1,Math.min(1,dx/FieldGeometry.HEAR_RADIUS));}
}
