package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Durable, ordered, deduplicated semantic notifications. No model text or visual frames. */
final class SemanticEvents {
    private final Path root,dir;
    private final String stream;
    private final Map<String,Long> ids=new HashMap<>();
    private long latest;
    private boolean healthy=true;
    SemanticEvents(Vault vault)throws IOException{
        root=vault.root;dir=vault.meta.resolve("semantic-events");
        safe(dir);Files.createDirectories(dir);
        Path header=safe(dir.resolve("stream.json"));
        if(!Files.exists(header)){
            try(var files=Files.list(dir)){
                if(files.anyMatch(p->p.getFileName().toString().endsWith(".event.json")))throw new IOException("Missing event stream identity");
            }
            write(header,obj("version",1,"stream",UUID.randomUUID().toString()));
        }
        var h=read(header);stream=s(h,"stream");
        if(n(h,"version",0)!=1||!UUID.fromString(stream).toString().equals(stream))throw new IOException("Invalid event stream identity");
        try(var files=Files.list(dir)){
            for(Path path:files.filter(p->p.getFileName().toString().endsWith(".event.json")).sorted().toList()){
                var row=read(safe(path));long sequence=sequence(row);
                if(sequence!=latest+1||!path.equals(file(sequence))||!s(row,"stream").equals(stream)||
                    n(row,"version",0)!=1||s(row,"event_id").isBlank()||ids.putIfAbsent(s(row,"event_id"),sequence)!=null)
                    throw new IOException("Invalid or discontinuous semantic event journal");
                latest=sequence;
            }
        }
    }
    private Path safe(Path path)throws IOException{
        for(Path p=path;!p.equals(root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked event storage excluded");
        return path;
    }
    private Path file(long sequence)throws IOException{return safe(dir.resolve(String.format(Locale.ROOT,"%020d.event.json",sequence)));}
    private static long sequence(Map<String,Object> row)throws IOException{
        Object raw=row.get("sequence");
        if(!(raw instanceof Number num)||num.longValue()<1||num.doubleValue()!=num.longValue())throw new IOException("Invalid event sequence");
        return num.longValue();
    }
    static Map<String,Object> outbox(String id,String type,Map<String,Object> data){
        return obj("event_id",id,"type",type,"time",Instant.now().toString(),"data",copy(data));
    }
    /** Caller persists outbox in the authoritative domain record first. */
    synchronized long publish(Map<String,Object> event)throws IOException{
        if(!healthy)throw new IOException("Semantic event journal requires reopen");
        String id=s(event,"event_id"),type=s(event,"type");
        if(id.isBlank()||id.length()>256||type.isBlank()||type.length()>80)throw new IOException("Invalid semantic event");
        Long previous=ids.get(id);
        if(previous!=null){
            var row=read(file(previous));
            if(!type.equals(s(row,"type"))||!Objects.equals(event.get("data"),row.get("data")))throw new IOException("Event identity collision");
            return previous;
        }
        long next=Math.addExact(latest,1);
        var row=copy(event);row.put("version",1);row.put("sequence",next);row.put("stream",stream);
        if(stringify(row).length()>16384)throw new IOException("Semantic event exceeds size limit");
        try{
            Path path=file(next);if(Files.exists(path))throw new IOException("Event sequence occupied");
            write(path,row);
            ids.put(id,next);latest=next;return next;
        }catch(IOException|RuntimeException ex){healthy=false;throw ex;}
    }
    synchronized Map<String,Object> cursor(){return obj("stream",stream,"cursor",latest,"healthy",healthy);}
    synchronized Map<String,Object> page(String requested,long after,int limit)throws IOException{
        if(!stream.equals(requested)||after<0||after>latest)throw new ApiRequests.Problem(409,"resnapshot_required","Event cursor is not in this stream; obtain a new snapshot");
        if(limit<1||limit>200)throw new IllegalArgumentException("Invalid event page size");
        long end=after+Math.min((long)limit,latest-after);
        var rows=arr();for(long i=after+1;i<=end;i++)rows.add(read(file(i)));
        return obj("stream",stream,"events",rows,"cursor",end,"high_water",latest,"more",end<latest,"healthy",healthy);
    }
}
