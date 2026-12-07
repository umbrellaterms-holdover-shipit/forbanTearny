package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Durable receiver for one explicitly initialized peer. No HTTP or automatic execution. Caller holds VaultLease. */
final class ReplicaInbox {
    static final long MAX_BYTES=16L*1024*1024;
    private static final long MAX_RECORD=8L*1024*1024;
    private final Vault vault;
    private final ReplicaIdentity identity;
    private final ReplicaIdentity.PairingCandidate pair;
    private final Path directory,head;
    private ReplicaInbox(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair)throws IOException{
        this.vault=vault;this.identity=identity;this.pair=pair;
        if(!identity.vaultId().equals(pair.vaultId())||!identity.replicaId().equals(pair.localReplica()))throw new IOException("Wrong local identity");
        directory=safe(vault.meta.resolve("replication").resolve(pair.peerReplica()));
        head=safe(directory.resolve("checkpoint.json"));
    }
    private Path safe(Path p)throws IOException{
        for(Path q=p;!q.equals(vault.root);q=q.getParent())if(Files.isSymbolicLink(q))throw new IOException("Linked replication storage");
        return p;
    }
    /** Explicit local bootstrap requires an actual matching full peer manifest. Not peer authentication. */
    static ReplicaInbox initialize(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
                                  RevisionManifest.Manifest peer)throws IOException{
        synchronized(vault){
            var inbox=new ReplicaInbox(vault,identity,pair);
            if(Files.exists(inbox.head,LinkOption.NOFOLLOW_LINKS))throw new IOException("Inbox already initialized");
            if(Files.exists(inbox.directory,LinkOption.NOFOLLOW_LINKS)){
                try(var paths=Files.list(inbox.directory)){if(paths.findAny().isPresent())throw new IOException("Existing replica state without checkpoint");}
            }
            var local=RevisionManifest.capture(vault,identity,null);
            String base=RevisionManifest.commonBase(pair,local,peer);
            write(inbox.head,obj("version",1,"pair",pair.json(),"frontier",base,"pending",null));
            return inbox;
        }
    }
    static ReplicaInbox resumeEnrollment(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
            RevisionManifest.Manifest peer)throws IOException{
        synchronized(vault){
            ReplicaEnrollmentStore.requirePending(vault,pair);
            var in=new ReplicaInbox(vault,identity,pair);
            if(!Files.exists(in.head,LinkOption.NOFOLLOW_LINKS))return initialize(vault,identity,pair,peer);
            if(!stringify(in.checkpoint()).equals(stringify(obj("version",1,"pair",pair.json(),"frontier",peer.digest(),"pending",null))))
                throw new IOException("Pending enrollment inbox changed");
            try(var entries=Files.newDirectoryStream(in.directory)){
                for(Path p:entries)if(!p.equals(in.head))throw new IOException("Unexpected pending enrollment inbox data");
            }
            return in;
        }
    }
    static ReplicaInbox open(Vault vault,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair)throws IOException{
        synchronized(vault){var inbox=new ReplicaInbox(vault,identity,pair);inbox.checkpoint();return inbox;}
    }
    private Map<String,Object> load(Path p)throws IOException{
        if(!Files.isRegularFile(safe(p),LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_RECORD)throw new IOException("Invalid replication record");
        try{return read(p);}catch(RuntimeException ex){throw new IOException("Malformed replication record",ex);}
    }
    private void save(Path p,Map<String,Object> row)throws IOException{
        if(stringify(row).getBytes(StandardCharsets.UTF_8).length>MAX_RECORD)throw new IOException("Replication record limit exceeded");
        write(safe(p),row);
    }
    private Map<String,Object> checkpoint()throws IOException{
        var row=load(head);Object pending=row.get("pending");
        if(!row.keySet().equals(Set.of("version","pair","frontier","pending"))||n(row,"version",0)!=1||
           !stringify(row.get("pair")).equals(stringify(pair.json()))||!ReplicaTransaction.hash(s(row,"frontier"))||
           pending!=null&&(!(pending instanceof String p)||!ReplicaTransaction.hash(p)))throw new IOException("Invalid replication checkpoint");
        return row;
    }
    private Path operation(ReplicaTransaction.Transaction tx)throws IOException{return safe(directory.resolve(tx.operationId()));}
    private Path record(ReplicaTransaction.Transaction tx)throws IOException{return safe(operation(tx).resolve("transaction.json"));}
    private Path blob(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        return safe(operation(tx).resolve(rev.sha256()+"-"+rev.bytes()+".part"));
    }
    private void scope(ReplicaTransaction.Transaction tx)throws IOException{
        if(!tx.origin().equals(pair.peerReplica())||!tx.delta().vaultId().equals(pair.vaultId()))throw new IOException("Transaction not from configured peer");
    }
    private Map<String,Object> receipt(ReplicaTransaction.Transaction tx)throws IOException{
        var row=load(record(tx));
        if(!row.keySet().equals(Set.of("version","transaction","digest","state","attempt"))||n(row,"version",0)!=1||
           !tx.digest().equals(s(row,"digest"))||!stringify(tx.json()).equals(stringify(row.get("transaction")))||
           !Set.of("pending","applied").contains(s(row,"state"))||!ReplicaTransaction.journalId(s(row,"attempt")))
            throw new IOException("Operation identity collision or corrupt receipt");
        return row;
    }
    private static Set<RevisionManifest.Revision> wanted(ReplicaTransaction.Transaction tx){
        var set=new HashSet<RevisionManifest.Revision>();
        for(var c:tx.delta().changes())if(c.after()!=null)set.add(c.after());
        return set;
    }
    static void limits(ReplicaTransaction.Transaction tx)throws IOException{
        long total=0;
        for(var rev:wanted(tx)){
            if(rev.bytes()>MAX_BYTES-total)throw new IOException("Incoming transaction exceeds staging budget");
            total+=rev.bytes();
        }
        total=0;
        for(var rev:tx.delta().readSet().values())if(rev!=null){
            if(rev.bytes()>MAX_BYTES-total)throw new IOException("Transaction exceeds read budget");
            total+=rev.bytes();
        }
        total=0;
        for(var c:tx.delta().changes())if(c.after()!=null){
            if(c.after().bytes()>MAX_BYTES-total)throw new IOException("Transaction exceeds write budget");
            total+=c.after().bytes();
        }
    }
    /** Persist operation before transfer; one pending operation per peer. Duplicate applied operations are receipts. */
    String accept(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            scope(tx);limits(tx);var cp=checkpoint();
            Path record=record(tx);
            if(Files.exists(record,LinkOption.NOFOLLOW_LINKS)){
                var row=receipt(tx);
                if(s(row,"state").equals("applied")){
                    finishCheckpoint(tx,cp);return "applied";
                }
            }
            Object pending=cp.get("pending");
            if(pending!=null&&!tx.operationId().equals(pending))throw new IOException("Another operation is pending");
            if(!tx.delta().base().equals(s(cp,"frontier")))throw new IOException("Transaction not at agreed frontier");
            if(!Files.exists(record,LinkOption.NOFOLLOW_LINKS)){
                var local=RevisionManifest.capture(vault,identity,null);ReplicaTransaction.verify(tx,local);
                save(record,obj("version",1,"transaction",tx.json(),"digest",tx.digest(),"state","pending","attempt",MutationService.newId()));
            }
            cp.put("pending",tx.operationId());save(head,cp);return "pending";
        }
    }
    private Map<String,Object> pending(ReplicaTransaction.Transaction tx)throws IOException{
        scope(tx);var cp=checkpoint();var row=receipt(tx);
        if(!tx.operationId().equals(cp.get("pending"))||!s(row,"state").equals("pending"))throw new IOException("No pending transaction");
        return row;
    }
    private void need(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        pending(tx);if(!wanted(tx).contains(rev))throw new IOException("Unexpected blob revision");
    }
    /** Durable prefix: reconnect asks for this offset. Whole hash checked before any application. */
    long offset(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){
            need(tx,rev);Path p=blob(tx,rev);
            if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return 0;
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>rev.bytes())throw new IOException("Invalid incoming blob");
            return Files.size(p);
        }
    }
    void append(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev,RevisionManifest.Chunk chunk)throws IOException{
        synchronized(vault){
            long at=offset(tx,rev);byte[] bytes=chunk.data();
            if(chunk.offset()!=at||bytes.length==0||bytes.length>rev.bytes()-at)throw new IOException("Unexpected blob extent");
            try(var out=FileChannel.open(blob(tx,rev),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                if(out.size()!=at)throw new IOException("Incoming blob changed");
                out.position(at);var data=ByteBuffer.wrap(bytes);while(data.hasRemaining())out.write(data);out.force(true);
            }
        }
    }
    void resetBlob(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){need(tx,rev);requireUnapplied(tx);Files.deleteIfExists(blob(tx,rev));}
    }
    /** Explicit local repair, never discard healthy data or an already committed intent. */
    void resetCorruptBlob(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){
            need(tx,rev);requireUnapplied(tx);
            Path p=blob(tx,rev);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())
                throw new IOException("Repair requires a complete staged regular blob");
            byte[] bytes=Files.readAllBytes(p);
            if(PortableHost.sha256(bytes).equals(rev.sha256()))throw new IOException("Staged blob is not corrupt");
            Files.delete(p);
        }
    }
    private String decode(byte[] data,RevisionManifest.Revision rev)throws IOException{
        if(data.length!=rev.bytes()||!PortableHost.sha256(data).equals(rev.sha256()))throw new IOException("Blob revision mismatch");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
    }
    private String staged(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        Path p=blob(tx,rev);
        if(rev.bytes()==0&&!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return decode(new byte[0],rev);
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Incomplete blob");
        return decode(Files.readAllBytes(p),rev);
    }
    private String live(String path,RevisionManifest.Revision rev)throws IOException{
        Path p=vault.path(path);
        if(rev==null){if(Files.exists(p,LinkOption.NOFOLLOW_LINKS))throw new IOException("Expected absent note");return null;}
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Note revision changed");
        return decode(Files.readAllBytes(p),rev);
    }
    private Map<String,Object> metadata(ReplicaTransaction.Transaction tx){
        return obj("action","replica-receive","replica_operation",tx.operationId(),"replica_digest",tx.digest(),"replica_origin",tx.origin());
    }
    private void finishCheckpoint(ReplicaTransaction.Transaction tx,Map<String,Object> cp)throws IOException{
        if(tx.operationId().equals(cp.get("pending"))){
            if(!s(cp,"frontier").equals(tx.delta().base()))throw new IOException("Unexpected pending frontier");
            cp.put("frontier",tx.delta().target());cp.put("pending",null);save(head,cp);
        }
        // A historical receipt must never roll a newer frontier back.
    }
    private void cleanup(ReplicaTransaction.Transaction tx)throws IOException{
        for(var rev:wanted(tx))Files.deleteIfExists(blob(tx,rev));
    }
    interface Fault{void afterCommit()throws IOException;}
    String apply(ReplicaTransaction.Transaction tx)throws IOException{return apply(tx,()->{});}
    String apply(ReplicaTransaction.Transaction tx,Fault fault)throws IOException{
        synchronized(vault){
            scope(tx);limits(tx);vault.mutations.requireHealthy();
            var cp=checkpoint();var row=receipt(tx);
            if(s(row,"state").equals("applied")){finishCheckpoint(tx,cp);cleanup(tx);return "applied";}
            pending(tx);String attempt=s(row,"attempt");
            var state=vault.mutations.replicationReceipt(attempt,metadata(tx));
            if(state.equals("rolled_back")){
                attempt=MutationService.newId();row.put("attempt",attempt);save(record(tx),row);state="missing";
            }
            if(state.equals("missing")){
                // Full-base equality is conservative: any divergence blocks, even unrelated edits.
                var local=RevisionManifest.capture(vault,identity,null);ReplicaTransaction.verify(tx,local);
                var reads=new TreeMap<String,String>();var before=new TreeMap<String,String>();var after=new TreeMap<String,String>();
                for(var e:tx.delta().readSet().entrySet())reads.put(e.getKey(),live(e.getKey(),e.getValue()));
                for(var c:tx.delta().changes()){
                    before.put(c.path(),reads.get(c.path()));after.put(c.path(),c.after()==null?null:staged(tx,c.after()));
                }
                vault.mutations.commitReplica(attempt,reads,before,after,metadata(tx),identity,tx.delta().base());
                fault.afterCommit();
            }else if(!state.equals("applied")&&!state.equals("undone"))throw new IOException("Mutation recovery required");
            // The journal, not the current files, proves prior application even if a user has edited since.
            row.put("state","applied");save(record(tx),row);finishCheckpoint(tx,cp);cleanup(tx);return "applied";
        }
    }
    /** Recover the pinned descriptor without a peer retransmitting it. Does not apply or fetch anything. */
    ReplicaTransaction.Transaction pendingTransaction()throws IOException{
        synchronized(vault){
            var cp=checkpoint();Object id=cp.get("pending");if(id==null)return null;
            var row=load(directory.resolve((String)id).resolve("transaction.json"));
            var tx=ReplicaTransaction.decode(row.get("transaction"));scope(tx);limits(tx);
            if(!tx.operationId().equals(id)||!tx.delta().base().equals(s(cp,"frontier")))throw new IOException("Pending descriptor mismatch");
            receipt(tx);return tx;
        }
    }
    /** Coordinator only: align an idle receive cursor after an acknowledged outgoing operation. */
    void alignIdle(String before,String target)throws IOException{
        synchronized(vault){
            var cp=checkpoint();
            if(cp.get("pending")!=null||!ReplicaTransaction.hash(target)||
               !s(cp,"frontier").equals(before)&&!s(cp,"frontier").equals(target))throw new IOException("Cannot align active or unrelated inbox");
            if(!s(cp,"frontier").equals(target)){cp.put("frontier",target);save(head,cp);}
        }
    }
    boolean appliedReceipt(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            scope(tx);if(!Files.exists(record(tx),LinkOption.NOFOLLOW_LINKS))return false;
            var row=receipt(tx);if(!s(row,"state").equals("applied"))return false;
            // Also complete a checkpoint interrupted between durable receipt and cursor publication.
            finishCheckpoint(tx,checkpoint());cleanup(tx);return true;
        }
    }
    /** Read the privately staged revision before application/cleanup, for the ancestor archive. */
    RevisionManifest.Chunk archiveChunk(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev,long offset,int length)throws IOException{
        synchronized(vault){
            need(tx,rev);
            if(offset<0||offset>=rev.bytes()||length<=0||length>RevisionManifest.MAX_CHUNK)throw new IOException("Invalid ancestor range");
            Path p=blob(tx,rev);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Incomplete incoming revision");
            byte[] data=new byte[(int)Math.min(length,rev.bytes()-offset)];
            try(var in=FileChannel.open(p,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
                in.position(offset);var dest=ByteBuffer.wrap(data);while(dest.hasRemaining())if(in.read(dest)<0)throw new EOFException("Truncated incoming revision");
            }
            return new RevisionManifest.Chunk(offset,data,PortableHost.sha256(data));
        }
    }
    /** Verify a negative receipt is truthful, including commit-before-receipt crash boundaries. */
    void requireUnapplied(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            scope(tx);vault.mutations.requireHealthy();
            if(!Files.exists(record(tx),LinkOption.NOFOLLOW_LINKS))return;
            var row=receipt(tx);
            if(s(row,"state").equals("applied"))throw new IOException("Operation already applied");
            String state=vault.mutations.replicationReceipt(s(row,"attempt"),metadata(tx));
            if(!Set.of("missing","rolled_back").contains(state))throw new IOException("Cannot promise nonapplication of committed or unresolved mutation");
        }
    }
    /** Only after the coordinator has persisted a negative receipt. No frontier movement. */
    void clearRetired(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            requireUnapplied(tx);
            var cp=checkpoint();
            if(tx.operationId().equals(cp.get("pending"))){cp.put("pending",null);save(head,cp);}
            cleanup(tx);
        }
    }
    String frontier()throws IOException{synchronized(vault){return s(checkpoint(),"frontier");}}
}
