package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Owner-local durable authority under the existing exclusive vault writer lease.
 * One instance per leased runtime. Peer identity, checkpoint and billing verification
 * MUST come from a trusted host adapter; this is not a wire authentication protocol. */
final class ExecutionOwnership {
    record Node(String vault,String replica,String stream){
        Node{uuid(vault);uuid(replica);uuid(stream);}
        Map<String,Object> json(){return obj("vault",vault,"replica",replica,"stream",stream);}
        static Node parse(Object raw){
            var m=map(raw);keys(m,"vault","replica","stream");
            return new Node(s(m,"vault"),s(m,"replica"),s(m,"stream"));
        }
    }
    record Fence(String activity,Node owner,long epoch){
        Fence{uuid(activity);Objects.requireNonNull(owner);if(epoch<1)throw new IllegalArgumentException("Invalid epoch");}
        Map<String,Object> json(){return obj("activity",activity,"owner",owner.json(),"epoch",epoch);}
        static Fence parse(Object raw){
            var m=map(raw);keys(m,"activity","owner","epoch");
            return new Fence(s(m,"activity"),Node.parse(m.get("owner")),integer(m,"epoch"));
        }
    }
    record Offer(Fence previous,Node target,String checkpoint,String transfer){
        Offer{
            Objects.requireNonNull(previous);Objects.requireNonNull(target);hash(checkpoint);uuid(transfer);
            if(!previous.owner().vault().equals(target.vault())||
                previous.owner().replica().equals(target.replica())||previous.owner().stream().equals(target.stream())||
                previous.epoch()==Long.MAX_VALUE)throw new IllegalArgumentException("Invalid ownership handoff");
        }
        Fence next(){return new Fence(previous.activity(),target,previous.epoch()+1);}
        Map<String,Object> json(){return obj("version",1,"previous",previous.json(),"target",target.json(),
            "checkpoint",checkpoint,"transfer",transfer);}
        String digest(){return PortableHost.sha256(stringify(json()));}
        static Offer parse(Object raw){
            var m=map(raw);keys(m,"version","previous","target","checkpoint","transfer");
            if(integer(m,"version")!=1)throw new IllegalArgumentException("Unsupported offer");
            return new Offer(Fence.parse(m.get("previous")),Node.parse(m.get("target")),s(m,"checkpoint"),s(m,"transfer"));
        }
    }
    record Receipt(Fence accepted,String offerDigest){
        Receipt{Objects.requireNonNull(accepted);hash(offerDigest);}
    }
    record Status(Fence fence,String checkpoint,boolean executable,boolean acknowledged,Offer outgoing,boolean needsCheckpoint){}
    private record Row(Fence fence,String checkpoint,Offer received,Offer outgoing,boolean acknowledged,boolean needsCheckpoint){}
    private final Path directory;
    private final Node local;
    private final Set<String> pinned=new HashSet<>();
    ExecutionOwnership(Path directory,Node local)throws IOException{
        this.directory=directory.toAbsolutePath().normalize();this.local=Objects.requireNonNull(local);
        for(Path p=this.directory;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked ownership directory");
        Files.createDirectories(this.directory);
    }
    private static void uuid(String value){
        if(value==null||!UUID.fromString(value).toString().equals(value))throw new IllegalArgumentException("Invalid ownership identity");
    }
    private static void hash(String value){
        if(value==null||!value.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid checkpoint digest");
    }
    private static void keys(Map<String,Object> m,String... names){
        if(!m.keySet().equals(Set.of(names)))throw new IllegalArgumentException("Invalid ownership record fields");
    }
    private static long integer(Map<String,Object> m,String k){
        Object value=m.get(k);if(!(value instanceof Long||value instanceof Integer))throw new IllegalArgumentException("Expected integer");
        return ((Number)value).longValue();
    }
    private Path file(String activity)throws IOException{
        uuid(activity);
        if(Files.isSymbolicLink(directory))throw new IOException("Linked ownership directory");
        Path p=directory.resolve(activity+".json");
        if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unsafe ownership record");
        return p;
    }
    private Row readRow(String activity)throws IOException{
        Path p=file(activity);
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(16385);
            if(bytes.length>16384)throw new IOException("Oversized ownership record");
            var m=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            // Earlier v1 rows lack the dirty flag. Active rows migrate conservatively.
            if(!m.containsKey("needs_checkpoint"))m.put("needs_checkpoint",m.get("outgoing")==null);
            keys(m,"version","local","fence","checkpoint","received","outgoing","acknowledged","needs_checkpoint");
            if(!(m.get("needs_checkpoint") instanceof Boolean))throw new IOException("Invalid checkpoint state");
            if(integer(m,"version")!=1||!local.equals(Node.parse(m.get("local")))||
                    !(m.get("acknowledged") instanceof Boolean))throw new IOException("Ownership record belongs to another host");
            Fence fence=Fence.parse(m.get("fence"));String checkpoint=s(m,"checkpoint");hash(checkpoint);
            Offer received=m.get("received")==null?null:Offer.parse(m.get("received"));
            Offer outgoing=m.get("outgoing")==null?null:Offer.parse(m.get("outgoing"));
            boolean ack=b(m,"acknowledged");
            if(!fence.activity().equals(activity)||!fence.owner().equals(local)||
                    (received==null?fence.epoch()!=1:!received.next().equals(fence))||
                    (outgoing!=null&&(!outgoing.previous().equals(fence)||!outgoing.checkpoint().equals(checkpoint)))||
                    (ack&&outgoing==null)||(outgoing!=null&&b(m,"needs_checkpoint")))throw new IOException("Invalid ownership transition record");
            return new Row(fence,checkpoint,received,outgoing,ack,b(m,"needs_checkpoint"));
        }catch(IllegalArgumentException malformed){throw new IOException("Malformed ownership record",malformed);}
    }
    private void save(Row row)throws IOException{
        write(file(row.fence().activity()),obj("version",1,"local",local.json(),"fence",row.fence().json(),
            "checkpoint",row.checkpoint(),"received",row.received()==null?null:row.received().json(),
            "outgoing",row.outgoing()==null?null:row.outgoing().json(),"acknowledged",row.acknowledged(),"needs_checkpoint",row.needsCheckpoint()));
    }
    synchronized Fence create(String checkpoint)throws IOException{
        hash(checkpoint);String activity=UUID.randomUUID().toString();
        if(Files.exists(file(activity),LinkOption.NOFOLLOW_LINKS))throw new IOException("Ownership ID collision");
        var fence=new Fence(activity,local,1);
        save(new Row(fence,checkpoint,null,null,false,false));return fence;
    }
    synchronized Status status(String activity)throws IOException{
        var row=readRow(activity);
        return new Status(row.outgoing()==null?row.fence():row.outgoing().next(),row.checkpoint(),
            row.outgoing()==null,row.acknowledged(),row.outgoing(),row.needsCheckpoint());
    }
    private Row require(Fence fence)throws IOException{
        var row=readRow(fence.activity());
        if(!row.fence().equals(fence)||row.outgoing()!=null)throw new IOException("Execution owner or epoch fenced");
        return row;
    }
    final class Pin implements AutoCloseable{
        private final Fence fence;
        private boolean closed;
        private Pin(Fence fence){this.fence=fence;}
        Fence fence(){return fence;}
        void check()throws IOException{synchronized(ExecutionOwnership.this){
            if(closed||!pinned.contains(fence.activity()))throw new IOException("Execution pin closed");
            require(fence);
        }}
        @Override public void close(){synchronized(ExecutionOwnership.this){
            if(!closed){closed=true;pinned.remove(fence.activity());}
        }}
    }
    synchronized Pin pin(Fence fence)throws IOException{
        var row=require(fence);
        if(pinned.contains(fence.activity()))throw new IOException("Activity already pinned");
        // Any admitted attempt may change the checkpoint. Persist this BEFORE execution.
        save(new Row(fence,row.checkpoint(),row.received(),null,false,true));
        pinned.add(fence.activity());
        return new Pin(fence);
    }
    synchronized void checkpoint(Fence fence,String digest)throws IOException{
        hash(digest);var row=require(fence);
        if(pinned.contains(fence.activity()))throw new IOException("Execution not drained");
        save(new Row(fence,digest,row.received(),null,false,false));
    }
    /** Irrevocable release BEFORE offer emission. No timeout or negative-ack rollback. */
    synchronized Offer release(Fence fence,Node target,String reviewedCheckpoint,boolean billingClear)throws IOException{
        hash(reviewedCheckpoint);
        var row=readRow(fence.activity());
        if(!row.fence().equals(fence))throw new IOException("Stale owner epoch");
        if(row.outgoing()!=null){
            var prior=row.outgoing();
            if(prior.target().equals(target)&&prior.checkpoint().equals(reviewedCheckpoint))return prior;
            throw new IOException("Already relinquished to a different exact handoff");
        }
        if(pinned.contains(fence.activity())||row.needsCheckpoint()||!billingClear||!row.checkpoint().equals(reviewedCheckpoint))
            throw new IOException("Drain, owner-local billing reconciliation and reviewed checkpoint required");
        var offer=new Offer(fence,target,reviewedCheckpoint,UUID.randomUUID().toString());
        save(new Row(fence,row.checkpoint(),row.received(),offer,false,false));return offer;
    }
    /** Returning to a previous owner requires the exact next hop from its prior target.
     * Skipped histories fail closed. Checkpoint must already have been verified. */
    synchronized Receipt accept(Offer offer,Node authenticatedSource,String verifiedCheckpoint)throws IOException{
        if(!offer.previous().owner().equals(authenticatedSource)||!offer.target().equals(local)||
                !offer.checkpoint().equals(verifiedCheckpoint))
            throw new IOException("Handoff source, target or checkpoint mismatch");
        String id=offer.previous().activity();Row prior=null;
        try{prior=readRow(id);}catch(NoSuchFileException absent){}
        if(prior!=null){
            if(offer.equals(prior.received()))return new Receipt(offer.next(),offer.digest());
            if(prior.outgoing()==null||!prior.outgoing().next().equals(offer.previous())||pinned.contains(id))
                throw new IOException("Conflicting or stale ownership handoff");
        }
        save(new Row(offer.next(),offer.checkpoint(),offer,null,false,false));
        return new Receipt(offer.next(),offer.digest());
    }
    synchronized void acknowledge(Offer offer,Receipt receipt,Node authenticatedTarget)throws IOException{
        var row=readRow(offer.previous().activity());
        if(!offer.equals(row.outgoing())||!offer.target().equals(authenticatedTarget)||
                !offer.next().equals(receipt.accepted())||!offer.digest().equals(receipt.offerDigest()))
            throw new IOException("Mismatched handoff receipt");
        if(!row.acknowledged())save(new Row(row.fence(),row.checkpoint(),row.received(),offer,true,false));
    }
}
