package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** One durable outgoing operation per peer, explicitly queued from an applied local journal. */
final class ReplicaOutbox {
    private static final long MAX_RECORD=8L*1024*1024;
    private final Vault vault;private final ReplicaIdentity identity;private final ReplicaIdentity.PairingCandidate pair;
    private final Path directory,head,blobs;
    private ReplicaOutbox(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair)throws IOException{
        this.vault=vault;this.identity=identity;this.pair=pair;
        if(!identity.vaultId().equals(pair.vaultId())||!identity.replicaId().equals(pair.localReplica()))throw new IOException("Wrong outbox identity");
        directory=safe(vault.meta.resolve("replication-outgoing").resolve(pair.peerReplica()));
        head=safe(directory.resolve("checkpoint.json"));blobs=safe(directory.resolve("blobs"));
    }
    private Path safe(Path p)throws IOException{
        for(Path q=p;!q.equals(vault.root);q=q.getParent())if(Files.isSymbolicLink(q))throw new IOException("Linked outgoing storage");
        return p;
    }
    static ReplicaOutbox initialize(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
                                    RevisionManifest.Manifest peer)throws IOException{
        synchronized(vault){
            var out=new ReplicaOutbox(vault,identity,pair);
            if(Files.exists(out.directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Outgoing state already exists");
            String base=RevisionManifest.commonBase(pair,RevisionManifest.capture(vault,identity,null),peer);
            out.save(obj("version",1,"pair",pair.json(),"frontier",base,"pending",null,"digest",null,"last_ack",null));
            return out;
        }
    }
    static ReplicaOutbox resumeEnrollment(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
            RevisionManifest.Manifest peer)throws IOException{
        synchronized(vault){
            ReplicaEnrollmentStore.requirePending(vault,pair);
            var out=new ReplicaOutbox(vault,identity,pair);
            var expected=obj("version",1,"pair",pair.json(),"frontier",peer.digest(),"pending",null,"digest",null,"last_ack",null);
            if(Files.exists(out.directory,LinkOption.NOFOLLOW_LINKS)){
                try(var entries=Files.newDirectoryStream(out.directory)){
                    for(Path p:entries)if(!p.equals(out.head))throw new IOException("Unexpected pending enrollment outbox data");
                }
                if(Files.exists(out.head,LinkOption.NOFOLLOW_LINKS)){
                    if(!stringify(out.load()).equals(stringify(expected)))throw new IOException("Pending enrollment outbox changed");
                }else out.save(expected);
                return out;
            }
            return initialize(vault,identity,pair,peer);
        }
    }
    static ReplicaOutbox open(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair)throws IOException{
        synchronized(vault){var out=new ReplicaOutbox(vault,identity,pair);out.load();return out;}
    }
    private Map<String,Object> load()throws IOException{
        if(!Files.isRegularFile(safe(head),LinkOption.NOFOLLOW_LINKS)||Files.size(head)>MAX_RECORD)throw new IOException("Invalid outbox checkpoint");
        try{
            var row=read(head);
            if(!row.keySet().equals(Set.of("version","pair","frontier","pending","digest","last_ack"))||n(row,"version",0)!=1||
               !stringify(pair.json()).equals(stringify(row.get("pair")))||!ReplicaTransaction.hash(s(row,"frontier")))throw new IOException("Invalid outbox checkpoint");
            if(row.get("last_ack")!=null&&!ReplicaTransaction.hash(s(row,"last_ack")))throw new IOException("Invalid acknowledgement");
            if(row.get("pending")==null){if(row.get("digest")!=null)throw new IOException("Unexpected pending digest");}
            else{
                var tx=ReplicaTransaction.decode(row.get("pending"));
                if(!tx.origin().equals(identity.replicaId())||!tx.delta().vaultId().equals(identity.vaultId())||
                   !tx.delta().base().equals(s(row,"frontier"))||!tx.digest().equals(s(row,"digest")))throw new IOException("Invalid pending descriptor");
            }
            return row;
        }catch(RuntimeException e){throw new IOException("Corrupt outbox",e);}
    }
    private static void checkSize(Map<String,Object> row)throws IOException{
        if(stringify(row).getBytes(StandardCharsets.UTF_8).length>MAX_RECORD)throw new IOException("Outgoing descriptor too large");
    }
    private void save(Map<String,Object> row)throws IOException{
        checkSize(row);
        write(safe(head),row);
    }
    private void preflight(Map<String,Object> row,ReplicaTransaction.Transaction tx)throws IOException{
        ReplicaInbox.limits(tx); // receiver read and write budgets apply before local staging
        var next=new LinkedHashMap<String,Object>(row);
        next.put("pending",tx.json());next.put("digest",tx.digest());checkSize(next);
    }
    boolean acknowledged(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            var row=load();
            return row.get("pending")==null&&tx.digest().equals(s(row,"last_ack"))&&tx.delta().target().equals(s(row,"frontier"));
        }
    }
    private Path blob(RevisionManifest.Revision r)throws IOException{return safe(blobs.resolve(r.sha256()+"-"+r.bytes()+".blob"));}
    private void clearBlobs()throws IOException{
        if(!Files.exists(safe(blobs),LinkOption.NOFOLLOW_LINKS))return;
        try(var paths=Files.newDirectoryStream(blobs)){
            for(Path p:paths){
                if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected staging entry");
                Files.delete(p);
            }
        }
    }
    private static Set<RevisionManifest.Revision> wanted(ReplicaTransaction.Transaction tx){
        var result=new HashSet<RevisionManifest.Revision>();
        for(var c:tx.delta().changes())if(c.after()!=null)result.add(c.after());return result;
    }
    ReplicaTransaction.Transaction enqueue(String journal,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=load();var tx=vault.mutations.replicationTransaction(journal,identity,base,target);
            if(row.get("pending")!=null){
                if(tx.digest().equals(s(row,"digest")))return tx;
                throw new IOException("Outgoing transaction already pending");
            }
            if(tx.digest().equals(s(row,"last_ack")))throw new IOException("Transaction already acknowledged");
            if(!tx.delta().base().equals(s(row,"frontier")))throw new IOException("Outgoing transaction not at frontier");
            long total=0;for(var r:wanted(tx)){
                if(r.bytes()>ReplicaInbox.MAX_BYTES-total)throw new IOException("Outgoing staging quota exceeded");total+=r.bytes();
            }
            preflight(row,tx);
            var after=vault.mutations.replicationAfter(journal,identity,base,target,tx);
            // Orphan blobs from interrupted admission or acknowledged transfers are safe to clear only with no pending transaction.
            clearBlobs();Files.createDirectories(safe(blobs));
            var done=new HashSet<RevisionManifest.Revision>();
            for(var change:tx.delta().changes()){
                var rev=change.after();if(rev==null||!done.add(rev))continue;
                String text=after.get(change.path());byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
                if(bytes.length!=rev.bytes()||!PortableHost.sha256(bytes).equals(rev.sha256()))throw new IOException("Journal blob mismatch");
                atomic(blob(rev),text);
            }
            // Publish descriptor last; no exposed operation can reference an incomplete stage.
            row.put("pending",tx.json());row.put("digest",tx.digest());save(row);return tx;
        }
    }
    /** Queue an explicitly captured full-base observation. Revalidate live bytes and persist before exposure. */
    ReplicaTransaction.Transaction enqueueObserved(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base,
            RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=load();
            if(!tx.origin().equals(identity.replicaId())||!tx.delta().vaultId().equals(identity.vaultId())||
               !tx.delta().base().equals(s(row,"frontier"))||!ReplicaTransaction.verify(tx,base).equals(target))
                throw new IOException("Observed delta does not match agreed base/target");
            if(row.get("pending")!=null){
                if(tx.equals(ReplicaTransaction.decode(row.get("pending"))))return tx;
                throw new IOException("Outgoing operation already pending");
            }
            if(!RevisionManifest.capture(vault,identity,null).equals(target))throw new IOException("Observed files changed before staging");
            long total=0;for(var rev:wanted(tx)){
                if(rev.bytes()>ReplicaInbox.MAX_BYTES-total)throw new IOException("Outgoing staging quota exceeded");total+=rev.bytes();
            }
            preflight(row,tx);
            clearBlobs();Files.createDirectories(safe(blobs));var done=new HashSet<RevisionManifest.Revision>();
            for(var change:tx.delta().changes()){
                var rev=change.after();if(rev==null||!done.add(rev))continue;
                Path source=vault.path(change.path());
                if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)||Files.size(source)!=rev.bytes())throw new IOException("Observed blob changed");
                byte[] bytes=Files.readAllBytes(source);
                if(bytes.length!=rev.bytes()||!PortableHost.sha256(bytes).equals(rev.sha256()))throw new IOException("Observed blob changed");
                String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                atomic(blob(rev),text);
            }
            row.put("pending",tx.json());row.put("digest",tx.digest());save(row);return tx;
        }
    }
    ReplicaTransaction.Transaction enqueueHistorical(String journal,boolean undo,ReplicaTransaction.Transaction tx,
            RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=load();
            if(!tx.origin().equals(identity.replicaId())||!tx.delta().vaultId().equals(identity.vaultId())||
               !tx.delta().base().equals(s(row,"frontier"))||!ReplicaTransaction.verify(tx,base).equals(target))
                throw new IOException("Historical operation outside agreed base");
            if(row.get("pending")!=null){
                if(tx.equals(ReplicaTransaction.decode(row.get("pending"))))return tx;
                throw new IOException("Outgoing operation already pending");
            }
            if(tx.digest().equals(s(row,"last_ack")))throw new IOException("Operation already acknowledged");
            long total=0;for(var r:wanted(tx)){
                if(r.bytes()>ReplicaInbox.MAX_BYTES-total)throw new IOException("Outgoing staging quota exceeded");total+=r.bytes();
            }
            preflight(row,tx);
            var after=vault.mutations.historicalAfter(journal,undo,identity,base,target,tx);
            clearBlobs();Files.createDirectories(safe(blobs));var done=new HashSet<RevisionManifest.Revision>();
            for(var change:tx.delta().changes()){
                var rev=change.after();if(rev==null||!done.add(rev))continue;
                String text=after.get(change.path());
                if(text==null)throw new IOException("Historical blob missing");
                byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
                if(bytes.length!=rev.bytes()||!PortableHost.sha256(bytes).equals(rev.sha256()))throw new IOException("Historical blob mismatch");
                atomic(blob(rev),text);
            }
            row.put("pending",tx.json());row.put("digest",tx.digest());save(row);return tx;
        }
    }
    ReplicaTransaction.Transaction pending()throws IOException{
        synchronized(vault){var row=load();return row.get("pending")==null?null:ReplicaTransaction.decode(row.get("pending"));}
    }
    RevisionManifest.Chunk chunk(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev,long offset,int length)throws IOException{
        synchronized(vault){
            var current=pending();
            if(current==null||!current.equals(tx)||!wanted(current).contains(rev)||offset<0||offset>rev.bytes()||
               length<=0||length>RevisionManifest.MAX_CHUNK)throw new IOException("Unexpected outgoing range");
            Path p=blob(rev);if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Missing staged blob");
            byte[] bytes=new byte[(int)Math.min(length,rev.bytes()-offset)];
            try(var in=FileChannel.open(p,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
                in.position(offset);var dest=ByteBuffer.wrap(bytes);while(dest.hasRemaining())if(in.read(dest)<0)throw new EOFException("Truncated staged blob");
            }
            return new RevisionManifest.Chunk(offset,bytes,PortableHost.sha256(bytes));
        }
    }
    /** Only call on a verified peer acknowledgement. No networking or implicit acknowledgement. */
    void acknowledge(ReplicaTransaction.Transaction tx,String operation,String digest,String target)throws IOException{
        synchronized(vault){
            if(!tx.operationId().equals(operation)||!tx.digest().equals(digest)||!tx.delta().target().equals(target))throw new IOException("Wrong acknowledgement");
            var row=load();
            if(row.get("pending")==null){
                if(digest.equals(s(row,"last_ack"))&&target.equals(s(row,"frontier"))){clearBlobs();return;}
                throw new IOException("No matching pending acknowledgement");
            }
            if(!tx.equals(ReplicaTransaction.decode(row.get("pending"))))throw new IOException("Acknowledgement is not for pending operation");
            row.put("frontier",target);row.put("pending",null);row.put("digest",null);row.put("last_ack",digest);save(row);
            clearBlobs();
        }
    }
    /** Coordinator only: align an idle outgoing cursor after an applied incoming operation. */
    void alignIdle(String before,String target)throws IOException{
        synchronized(vault){
            var row=load();
            if(row.get("pending")!=null||!ReplicaTransaction.hash(target)||
               !s(row,"frontier").equals(before)&&!s(row,"frontier").equals(target))throw new IOException("Cannot align active or unrelated outbox");
            if(!s(row,"frontier").equals(target)){
                row.put("frontier",target);row.put("last_ack",null);save(row);
            }
        }
    }
    /** Only after an authenticated negative receipt is durably retained by the coordinator. */
    void clearRetired(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            var row=load();
            if(row.get("pending")==null)return;
            if(!tx.equals(ReplicaTransaction.decode(row.get("pending"))))throw new IOException("Unrelated outgoing operation");
            if(!tx.delta().base().equals(s(row,"frontier")))throw new IOException("Retirement base mismatch");
            row.put("pending",null);row.put("digest",null);save(row);
            clearBlobs();
        }
    }
    String frontier()throws IOException{synchronized(vault){return s(load(),"frontier");}}
}
