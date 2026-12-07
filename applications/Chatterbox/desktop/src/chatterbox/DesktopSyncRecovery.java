package chatterbox;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Durable client-only retry for explicitly approved synchronization writes. */
final class DesktopSyncRecovery {
    private static final int MAX=5*1024*1024;
    record Scope(String endpoint,String vault,String replica,String stream) {
        Scope {
            if(!endpoint.equals("local")&&!OxygenClient.validate(java.net.URI.create(endpoint)).toString().equals(endpoint))
                throw new IllegalArgumentException("Invalid recovery endpoint");
            uuid(vault);uuid(replica);uuid(stream);
            if(vault.equals(replica))throw new IllegalArgumentException("Replica identity collision");
        }
    }
    record Record(Scope scope,OxygenClient.Command command) {
        Record {
            Objects.requireNonNull(scope);
            if(!command.method().equals("POST")||!Set.of("/v1/sync/prepare","/v1/sync/conflict/apply","/v1/sync/reanchor").contains(command.route()))
                throw new IllegalArgumentException("Not a recoverable sync command");
            var body=map(parse(command.body()));uuid(s(body,"peer"));
            if(command.route().endsWith("/apply")){hash(s(body,"id"));hash(s(body,"preview_digest"));}
            if(command.route().endsWith("/reanchor")){hash(s(body,"expected_frontier"));if(body.containsKey("settlement_digest"))hash(s(body,"settlement_digest"));}
        }
    }
    private static void uuid(String value){if(!UUID.fromString(value).toString().equals(value))throw new IllegalArgumentException("Invalid identity");}
    private static void hash(String value){if(!value.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid digest");}
    interface Sender{Map<String,Object> send(OxygenClient.Command command)throws Exception;}
    private interface Locked<T>{T run()throws Exception;}
    private final Path file,lock;
    DesktopSyncRecovery(Path path){file=path.toAbsolutePath();lock=file.resolveSibling(file.getFileName()+".lock");}
    private synchronized <T>T locked(Locked<T> action)throws Exception{
        Files.createDirectories(file.getParent());
        if(Files.isSymbolicLink(file.getParent())||Files.isSymbolicLink(file)||Files.isSymbolicLink(lock))
            throw new IOException("Linked recovery storage");
        try(var channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            var lease=channel.tryLock()){
            if(lease==null)throw new IOException("Sync recovery is in use");
            return action.run();
        }catch(OverlappingFileLockException ex){throw new IOException("Sync recovery is in use",ex);}
    }
    private Record readRecord()throws IOException{
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid sync recovery storage");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX+1);
            if(bytes.length>MAX)throw new IOException("Sync recovery record too large");
            var row=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            if(n(row,"version",0)!=1||!row.keySet().equals(Set.of("version","endpoint","vault","replica","stream","method","route","key","body")))
                throw new IOException("Unsupported sync recovery record");
            return new Record(new Scope(s(row,"endpoint"),s(row,"vault"),s(row,"replica"),s(row,"stream")),
                new OxygenClient.Command(s(row,"method"),s(row,"route"),s(row,"key"),s(row,"body")));
        }catch(RuntimeException ex){throw new IOException("Invalid sync recovery record",ex);}
    }
    private void persist(Record record)throws IOException{
        var a=record.scope();var c=record.command();
        String encoded=stringify(obj("version",1,"endpoint",a.endpoint(),"vault",a.vault(),"replica",a.replica(),"stream",a.stream(),
            "method",c.method(),"route",c.route(),"key",c.key(),"body",c.body()));
        if(encoded.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IOException("Sync recovery record too large");
        atomic(file,encoded);
        if(!record.equals(readRecord()))throw new IOException("Sync recovery record could not be confirmed");
    }
    Record load()throws Exception{return locked(this::readRecord);}
    Map<String,Object> submit(Record record,Sender sender)throws Exception{
        return locked(()->{
            if(readRecord()!=null)throw new IOException("Resolve the saved sync command before submitting another");
            persist(record);return dispatch(record,sender);
        });
    }
    Map<String,Object> retry(Record record,Scope selected,Sender sender)throws Exception{
        return locked(()->{
            if(!record.scope().equals(selected)||!record.equals(readRecord()))throw new IOException("Sync recovery scope or record changed");
            return dispatch(record,sender);
        });
    }
    private Map<String,Object> dispatch(Record record,Sender sender)throws Exception{
        var reply=sender.send(record.command());
        validateReceipt(record.command(),reply);
        Files.delete(file);
        return reply;
    }
    void discard(Record record)throws Exception{
        locked(()->{
            if(!record.equals(readRecord()))throw new IOException("Sync recovery record changed");
            Files.delete(file);return null;
        });
    }
    static void validateReceipt(OxygenClient.Command command,Map<String,Object> reply)throws IOException{
        var body=map(parse(command.body()));
        if(command.route().equals("/v1/sync/prepare")){
            if(!s(body,"peer").equals(s(reply,"peer_replica"))||!Boolean.FALSE.equals(reply.get("transferred"))||!(reply.get("staged") instanceof Boolean))
                throw new IOException("Unexpected staging receipt");
            if(b(reply,"staged")){
                try{hash(s(reply,"pending_operation"));hash(s(reply,"digest"));hash(s(reply,"target"));}
                catch(IllegalArgumentException ex){throw new IOException("Incomplete staged receipt",ex);}
            }
        }else if(command.route().equals("/v1/sync/reanchor")){
            if(!s(body,"peer").equals(s(reply,"peer_replica"))||!s(body,"expected_frontier").equals(s(reply,"frontier"))||
                !Boolean.TRUE.equals(reply.get("reanchored"))||!Boolean.FALSE.equals(reply.get("transferred"))||
                !Boolean.FALSE.equals(reply.get("peer_acknowledged")))throw new IOException("Unexpected reanchor receipt");
        }else if(!s(body,"peer").equals(s(reply,"peer"))||!s(body,"id").equals(s(reply,"conflict"))||
            !s(body,"preview_digest").equals(s(reply,"preview_digest"))||!Boolean.TRUE.equals(reply.get("applied"))||
            !Boolean.FALSE.equals(reply.get("peer_acknowledged"))||s(reply,"mutation_id").isBlank())
            throw new IOException("Unexpected resolution receipt");
    }
}
