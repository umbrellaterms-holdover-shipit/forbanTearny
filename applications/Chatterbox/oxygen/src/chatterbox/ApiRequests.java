package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Durable write receipts. An ambiguous dispatch is never automatically repeated. */
final class ApiRequests {
    record Reply(int status,Map<String,Object> body){}
    interface Operation{Reply run()throws IOException;}
    static final class Problem extends IOException{
        final int status;final String code;
        Problem(int status,String code,String message){super(message);this.status=status;this.code=code;}
        Reply reply(){return error(status,code,getMessage());}
    }
    static Reply error(int status,String code,String message){return new Reply(status,obj("error",obj("code",code,"message",message)));}
    private final Path root,directory;
    private final SemanticEvents events;
    ApiRequests(Vault vault){this(vault,null);}
    ApiRequests(Vault vault,SemanticEvents events){
        root=vault.root;directory=vault.meta.resolve("api-requests");this.events=events;
    }
    void recoverEvents()throws IOException{
        if(events==null||!Files.isDirectory(directory))return;
        try(var files=Files.list(directory)){
            for(Path p:files.filter(x->x.getFileName().toString().endsWith(".json")).sorted().toList()){
                String name=p.getFileName().toString();var row=read(file(name.substring(0,name.length()-5)));
                flushEvent(row);
            }
        }
    }
    private void flushEvent(Map<String,Object> row)throws IOException{
        if(events!=null&&row.get("event_outbox") instanceof Map<?,?>)events.publish(map(row.get("event_outbox")));
    }
    private Path file(String key)throws IOException{
        try{if(!UUID.fromString(key).toString().equals(key))throw new IllegalArgumentException();}
        catch(RuntimeException ex){throw new Problem(400,"invalid_idempotency_key","Idempotency-Key must be a canonical UUID");}
        Path file=directory.resolve(key+".json");
        for(Path p=file;!p.equals(root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked API receipt storage");
        return file;
    }
    Reply execute(String key,String fingerprint,Operation operation)throws IOException{return execute(key,fingerprint,"",operation);}
    synchronized Reply execute(String key,String fingerprint,String route,Operation operation)throws IOException{
        Path path=file(key);
        if(Files.isRegularFile(path)){
            var prior=read(path);
            if(n(prior,"version",0)!=1||!s(prior,"key").equals(key))throw new IOException("Invalid API receipt");
            if(!s(prior,"fingerprint").equals(fingerprint))
                throw new Problem(409,"idempotency_conflict","Key already belongs to a different request");
            if(!s(prior,"state").equals("completed"))
                throw new Problem(409,"outcome_unknown","Request may already have taken effect; inspect resource state before further action");
            flushEvent(prior);return new Reply(n(prior,"status",500),map(prior.get("body")));
        }
        var row=obj("version",1,"key",key,"fingerprint",fingerprint,"state","prepared","created",Instant.now().toString());
        write(path,row);
        Reply result;
        try{result=operation.run();}
        catch(Problem ex){result=ex.reply();}
        // Unexpected persistence/transport failures leave the prepared record.
        // A retry cannot dispatch twice even if the side effect preceded failure.
        row.put("status",result.status());row.put("body",result.body());row.put("state","completed");
        if(events!=null&&result.status()>=200&&result.status()<300){
            var data=obj("request_id",key,"route",route,"status",result.status());
            for(String field:List.of("id","activity_id","mutation_id","path"))if(result.body().get(field) instanceof String value&&value.length()<=1024)data.put(field,value);
            row.put("event_outbox",SemanticEvents.outbox("request:"+key,"resource.changed",data));
        }
        write(path,row);flushEvent(row);
        return result;
    }
}
