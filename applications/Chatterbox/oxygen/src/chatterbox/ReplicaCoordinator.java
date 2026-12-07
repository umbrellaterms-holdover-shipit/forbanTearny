package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** One bidirectional local coordination lane per peer. No transport or autonomous admission. */
final class ReplicaCoordinator {
    private final Vault vault;
    private final ReplicaIdentity.PairingCandidate pair;
    private final Path file;
    private final ReplicaInbox inbox;
    private final ReplicaOutbox outbox;
    private final ReplicaAncestorStore ancestors;
    private final ReplicaRetirement retirements;
    private final ReplicaTombstones tombstones;
    private static final long MAX_RECORD=8L*1024*1024;
    private ReplicaCoordinator(Vault vault,ReplicaIdentity.PairingCandidate pair,ReplicaInbox in,ReplicaOutbox out)throws IOException{
        this.vault=vault;this.pair=pair;inbox=in;outbox=out;
        ancestors=new ReplicaAncestorStore(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica());
        retirements=new ReplicaRetirement(vault,pair);tombstones=new ReplicaTombstones(vault,pair);
        file=vault.meta.resolve("replication-coordination").resolve(pair.peerReplica()+".json");
        safe();
    }
    private void safe()throws IOException{
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked coordination state");
    }
    static ReplicaCoordinator initialize(Vault v,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
                                         RevisionManifest.Manifest peer)throws IOException{
        synchronized(v){
            var local=RevisionManifest.capture(v,identity,null);String base=RevisionManifest.commonBase(pair,local,peer);
            new ReplicaAncestorStore(v,identity,pair.peerReplica()).seed(local);
            var in=ReplicaInbox.initialize(v,identity,pair,peer);
            var out=ReplicaOutbox.initialize(v,identity,pair,peer);
            var result=new ReplicaCoordinator(v,pair,in,out);
            if(Files.exists(result.file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Coordinator already initialized");
            result.save(obj("version",1,"pair",pair.json(),"frontier",base,"direction",null,"transaction",null,"digest",null));
            return result;
        }
    }
    /** Resume only a credential-backed pending enrollment, never adopt arbitrary prototype state. */
    static ReplicaCoordinator resumeEnrollment(Vault v,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair,
            RevisionManifest.Manifest peer,ReplicaEnrollmentStore.Fault fault)throws IOException{
        synchronized(v){
            ReplicaEnrollmentStore.requirePending(v,pair);
            String base=RevisionManifest.commonBase(pair,RevisionManifest.capture(v,identity,null),peer);
            new ReplicaAncestorStore(v,identity,pair.peerReplica()).seed(peer);fault.after("ancestor");
            var in=ReplicaInbox.resumeEnrollment(v,identity,pair,peer);fault.after("inbox");
            var out=ReplicaOutbox.resumeEnrollment(v,identity,pair,peer);fault.after("outbox");
            var lane=new ReplicaCoordinator(v,pair,in,out);
            var expected=obj("version",1,"pair",pair.json(),"frontier",base,"direction",null,"transaction",null,"digest",null);
            if(Files.exists(lane.file,LinkOption.NOFOLLOW_LINKS)){
                if(!stringify(lane.load()).equals(stringify(expected)))throw new IOException("Pending enrollment coordinator changed");
            }else lane.save(expected);
            fault.after("coordinator");return lane;
        }
    }
    static ReplicaCoordinator open(Vault v,ReplicaIdentity identity,ReplicaIdentity.PairingCandidate pair)throws IOException{
        synchronized(v){
            var result=new ReplicaCoordinator(v,pair,ReplicaInbox.open(v,identity,pair),ReplicaOutbox.open(v,identity,pair));
            result.reconcile();return result;
        }
    }
    /** Discover only previously initialized local coordinators. No inferred pairing, scan or transport. */
    static List<ReplicaIdentity.PairingCandidate> configured(Vault v,ReplicaIdentity identity,String stream)throws IOException{
        synchronized(v){
            Path dir=v.meta.resolve("replication-coordination");
            for(Path p=dir;!p.equals(v.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked coordination inventory");
            if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))return List.of();
            var result=new ArrayList<ReplicaIdentity.PairingCandidate>();int seen=0;
            try(var files=Files.newDirectoryStream(dir)){
                for(Path file:files){
                    if(++seen>64)throw new IOException("Coordination inventory exceeds display limit");
                    String name=file.getFileName().toString();
                    if(!name.matches("[0-9a-f-]{36}\\.json")||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_RECORD)
                        throw new IOException("Unexpected coordination inventory entry");
                    try{
                        var row=read(file);var p=map(row.get("pair"));
                        var pair=new ReplicaIdentity.PairingCandidate(s(p,"vault_id"),s(p,"local_replica"),s(p,"peer_replica"),
                            s(p,"local_stream"),s(p,"peer_stream"),s(p,"common_base"));
                        if(!pair.vaultId().equals(identity.vaultId())||!pair.localReplica().equals(identity.replicaId())||
                           !pair.localStream().equals(stream)||!name.equals(pair.peerReplica()+".json")||
                           !stringify(pair.json()).equals(stringify(p)))throw new IOException("Coordination inventory identity mismatch");
                        if(ReplicaEnrollmentStore.visible(v,pair))result.add(pair);
                    }catch(RuntimeException invalid){throw new IOException("Malformed coordination inventory",invalid);}
                }
            }
            result.sort(Comparator.comparing(ReplicaIdentity.PairingCandidate::peerReplica));
            return List.copyOf(result);
        }
    }
    /** Reports durable metadata, completing any already-approved checkpoint recovery.
     * Does not scan live notes, stage operations or expose retained content. */
    Map<String,Object> summary()throws IOException{
        synchronized(vault){
            var row=reconcile();String direction=s(row,"direction","idle");
            var tx=row.get("transaction")==null||direction.equals("settle")?null:ReplicaTransaction.decode(row.get("transaction"));
            var last=row.get("last_settlement")==null?null:Settlement.parse(row.get("last_settlement"));
            var ids=conflicts();
            return obj("peer_replica",pair.peerReplica(),"frontier",s(row,"frontier"),"direction",direction,
                "pending_operation",tx==null?null:tx.operationId(),"pending_changes",tx==null?0:tx.delta().changes().size(),
                "settlement_prepared",direction.equals("settle"),"last_settlement",last==null?null:last.digest(),
                "retained_conflicts",ids.size(),"network_enabled",false);
        }
    }
    private Map<String,Object> load()throws IOException{
        safe();if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_RECORD)throw new IOException("Invalid coordinator state");
        try{
            var row=read(file);
            if(!row.keySet().equals(Set.of("version","pair","frontier","direction","transaction","digest"))&&
               !row.keySet().equals(Set.of("version","pair","frontier","direction","transaction","digest","last_settlement"))||n(row,"version",0)!=1||
               !stringify(pair.json()).equals(stringify(row.get("pair")))||!ReplicaTransaction.hash(s(row,"frontier")))throw new IOException("Invalid coordination header");
            if(row.get("last_settlement")!=null)settlementScope(Settlement.parse(row.get("last_settlement")));
            if(row.get("direction")==null){
                if(row.get("transaction")!=null||row.get("digest")!=null)throw new IOException("Idle coordinator has transaction");
            }else if(s(row,"direction").equals("settle")){settlement(row);
            }else{
                String direction=s(row,"direction");
                if(!Set.of("in","out").contains(direction))throw new IOException("Invalid direction");
                var tx=ReplicaTransaction.decode(row.get("transaction"));
                if(!tx.digest().equals(s(row,"digest"))||!tx.delta().base().equals(s(row,"frontier"))||
                   !tx.delta().vaultId().equals(pair.vaultId())||
                   !tx.origin().equals(direction.equals("in")?pair.peerReplica():pair.localReplica()))throw new IOException("Invalid active transaction");
            }
            return row;
        }catch(RuntimeException e){throw new IOException("Corrupt coordination state",e);}
    }
    private static void checkSize(Map<String,Object> row)throws IOException{
        if(stringify(row).getBytes(StandardCharsets.UTF_8).length>MAX_RECORD)throw new IOException("Coordinator record exceeds limit");
    }
    private void save(Map<String,Object> row)throws IOException{
        safe();checkSize(row);
        write(file,row);
    }
    private void preflight(Map<String,Object> row,String direction,ReplicaTransaction.Transaction tx)throws IOException{
        ReplicaInbox.limits(tx);
        var next=new LinkedHashMap<String,Object>(row);
        next.put("direction",direction);next.put("transaction",tx.json());next.put("digest",tx.digest());checkSize(next);
    }
    void preflightOutgoing(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){preflight(reconcile(),"out",tx);}
    }
    boolean acknowledgedOutgoing(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){return direction().equals("idle")&&outbox.acknowledged(tx);}
    }
    private void active(Map<String,Object> row,String direction,ReplicaTransaction.Transaction tx)throws IOException{
        row.put("direction",direction);row.put("transaction",tx.json());row.put("digest",tx.digest());save(row);
    }
    /** Recover any single interrupted transition by inspecting both durable side checkpoints.
     * No knowledge writes, transfer or model calls occur here.
     */
    private Map<String,Object> reconcile()throws IOException{
        var row=load();String base=s(row,"frontier"),a=inbox.frontier(),b=outbox.frontier();
        var in=inbox.pendingTransaction();var out=outbox.pending();
        if(in!=null&&out!=null)throw new IOException("Opposing operations already pending; explicit repair required");
        if(s(row,"direction").equals("settle")){
            var proposal=settlement(row);String target=proposal.target();
            if(in!=null||out!=null)throw new IOException("Transfer pending during settlement");
            if(!b(map(row.get("transaction")),"approved")){
                if(!a.equals(base)||!b.equals(base))throw new IOException("Unapproved settlement frontier changed");
                return row;
            }
            if((!a.equals(base)&&!a.equals(target))||(!b.equals(base)&&!b.equals(target)))throw new IOException("Settlement checkpoint mismatch");
            tombstones.retain(proposal.digest(),ancestors.manifest(base),ancestors.manifest(target));
            inbox.alignIdle(base,target);outbox.alignIdle(base,target);
            row.put("frontier",target);row.put("last_settlement",proposal.json());row.put("direction",null);row.put("transaction",null);row.put("digest",null);save(row);return row;
        }
        if(row.get("direction")==null){
            if(!a.equals(base)||!b.equals(base))throw new IOException("Idle frontier disagreement");
            var pending=in!=null?in:out;
            if(pending!=null){
                if(!pending.delta().base().equals(base))throw new IOException("Unrecorded operation has wrong base");
                active(row,in!=null?"in":"out",pending);
            }
            return row;
        }
        boolean incoming=s(row,"direction").equals("in");
        var tx=ReplicaTransaction.decode(row.get("transaction"));String target=tx.delta().target();
        var pending=incoming?in:out;var opposite=incoming?out:in;
        // Negative receipt precedes clearing staging; recovery completes the same non-application transition.
        if(retirements.find(tx)!=null){
            if(opposite!=null||!a.equals(base)||!b.equals(base)||pending!=null&&!pending.equals(tx))
                throw new IOException("Retired operation has inconsistent lane");
            if(incoming)inbox.clearRetired(tx);else outbox.clearRetired(tx);
            row.put("direction",null);row.put("transaction",null);row.put("digest",null);save(row);return row;
        }
        String activeFrontier=incoming?a:b,idleFrontier=incoming?b:a;
        if(opposite!=null)throw new IOException("Opposing operation while lane reserved");
        if(pending!=null){
            if(!pending.equals(tx)||!activeFrontier.equals(base)||!idleFrontier.equals(base))throw new IOException("Pending lane mismatch");
            return row;
        }
        // The active side has already published its durable receipt. Finish aligning the idle side,
        // then publish the common frontier. Restart can repeat alignment after either boundary.
        if(!activeFrontier.equals(target)||!idleFrontier.equals(base)&&!idleFrontier.equals(target))
            throw new IOException("Active operation disappeared without acknowledgement");
        tombstones.retain(tx.operationId(),ancestors.manifest(base),ancestors.manifest(target)); // before common frontier publication
        if(incoming)outbox.alignIdle(base,target);else inbox.alignIdle(base,target);
        row.put("frontier",target);row.put("direction",null);row.put("transaction",null);row.put("digest",null);save(row);
        return row;
    }
    private Map<String,Object> requireLane(String direction,ReplicaTransaction.Transaction tx)throws IOException{
        var row=reconcile();rejectRetired(tx);
        if(!direction.equals(s(row,"direction"))||!tx.equals(ReplicaTransaction.decode(row.get("transaction"))))
            throw new IOException("Operation does not own replication lane");
        return row;
    }
    ReplicaTransaction.Transaction enqueue(String journal,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(row.get("direction")!=null&&!s(row,"direction").equals("out"))throw new IOException("Incoming operation already pending");
            if(!base.digest().equals(s(row,"frontier")))throw new IOException("Wrong shared base");
            var proposed=vault.mutations.replicationTransaction(journal,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),base,target);
            rejectRetired(proposed);preflight(row,"out",proposed);
            var tx=outbox.enqueue(journal,base,target);reconcile();return tx;
        }
    }
    boolean matchesPair(ReplicaIdentity.PairingCandidate expected){return pair.equals(expected);}
    String peerReplica(){return pair.peerReplica();}
    String localReplica(){return pair.localReplica();}
    String vaultId(){return pair.vaultId();}
    ReplicaTransaction.Transaction enqueueObserved(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base,
            RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(row.get("direction")!=null&&!s(row,"direction").equals("out"))throw new IOException("Incoming operation already pending");
            if(!base.digest().equals(s(row,"frontier")))throw new IOException("Wrong shared base");
            rejectRetired(tx);preflight(row,"out",tx);
            var queued=outbox.enqueueObserved(tx,base,target);reconcile();return queued;
        }
    }
    ReplicaTransaction.Transaction enqueueHistorical(String journal,boolean undo,ReplicaTransaction.Transaction tx,
            RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(row.get("direction")!=null&&!s(row,"direction").equals("out"))throw new IOException("Incoming operation already pending");
            if(!base.digest().equals(s(row,"frontier")))throw new IOException("Wrong shared base");
            rejectRetired(tx);preflight(row,"out",tx);
            var queued=outbox.enqueueHistorical(journal,undo,tx,base,target);reconcile();return queued;
        }
    }
    String accept(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            var row=reconcile();
            rejectRetired(tx);
            // Historical receipts are safe to query without reserving or moving a lane.
            if(inbox.appliedReceipt(tx))return "applied";
            if(row.get("direction")!=null&&!s(row,"direction").equals("in"))throw new IOException("Outgoing operation already pending");
            if(!tx.delta().base().equals(s(row,"frontier")))throw new IOException("Wrong shared base");
            preflight(row,"in",tx);
            String result=inbox.accept(tx);reconcile();return result;
        }
    }
    long incomingOffset(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){requireLane("in",tx);return inbox.offset(tx,rev);}
    }
    void append(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev,RevisionManifest.Chunk chunk)throws IOException{
        synchronized(vault){requireLane("in",tx);inbox.append(tx,rev,chunk);}
    }
    void reset(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){requireLane("in",tx);inbox.resetBlob(tx,rev);}
    }
    void resetCorrupt(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){requireLane("in",tx);inbox.resetCorruptBlob(tx,rev);}
    }
    RevisionManifest.Chunk chunk(ReplicaTransaction.Transaction tx,RevisionManifest.Revision rev,long offset,int length)throws IOException{
        synchronized(vault){requireLane("out",tx);return outbox.chunk(tx,rev,offset,length);}
    }
    interface Fault{void afterSide()throws IOException;}
    String apply(ReplicaTransaction.Transaction tx)throws IOException{return apply(tx,()->{});}
    String apply(ReplicaTransaction.Transaction tx,Fault fault)throws IOException{
        synchronized(vault){
            reconcile();rejectRetired(tx);
            if(inbox.appliedReceipt(tx))return "applied";
            requireLane("in",tx);
            tombstones.preflight(tx.operationId(),ancestors.manifest(tx.delta().base()),ReplicaTransaction.verify(tx,ancestors.manifest(tx.delta().base())));
            ancestors.advance(tx,(path,rev,offset,length)->inbox.archiveChunk(tx,rev,offset,length));
            String result=inbox.apply(tx);fault.afterSide();reconcile();return result;
        }
    }
    void acknowledge(ReplicaTransaction.Transaction tx,String operation,String digest,String target)throws IOException{
        acknowledge(tx,operation,digest,target,()->{});
    }
    void acknowledge(ReplicaTransaction.Transaction tx,String operation,String digest,String target,Fault fault)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(row.get("direction")==null&&s(row,"frontier").equals(target)){
                outbox.acknowledge(tx,operation,digest,target);return;
            }
            requireLane("out",tx);
            if(!tx.operationId().equals(operation)||!tx.digest().equals(digest)||!tx.delta().target().equals(target))throw new IOException("Wrong acknowledgement");
            tombstones.preflight(tx.operationId(),ancestors.manifest(tx.delta().base()),ReplicaTransaction.verify(tx,ancestors.manifest(tx.delta().base())));
            ancestors.advance(tx,(path,rev,offset,length)->outbox.chunk(tx,rev,offset,length));
            outbox.acknowledge(tx,operation,digest,target);fault.afterSide();reconcile();
        }
    }
    /** Preflight evidence intake before receiving any content. Does not reserve or change either lane. */
    void checkConflictIntake(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            var row=reconcile();String frontier=s(row,"frontier");
            if(!pair.peerReplica().equals(tx.origin())||!pair.vaultId().equals(tx.delta().vaultId())||
                !frontier.equals(tx.delta().base()))throw new IOException("Conflict does not extend agreed peer frontier");
            rejectRetired(tx);
            if(inbox.appliedReceipt(tx))throw new IOException("Operation already applied");
            ReplicaInbox.limits(tx);
            var identity=new ReplicaIdentity(pair.vaultId(),pair.localReplica());
            new ReplicaConflictStore(vault,identity,pair.peerReplica()).checkAdmission(tx,ancestors.manifest(frontier));
        }
    }
    /** Explicit conflict intake from a trusted local/staged chunk source. The peer must already
     * be authenticated by the caller. This never accepts, acknowledges or advances either lane.
     * Source must not perform network IO or acquire another vault monitor here.
     */
    String preserveConflict(ReplicaTransaction.Transaction tx,ReplicaAncestorStore.Source source)throws IOException{
        synchronized(vault){
            var row=reconcile();String frontier=s(row,"frontier");
            if(!pair.peerReplica().equals(tx.origin())||!pair.vaultId().equals(tx.delta().vaultId())||
               !frontier.equals(tx.delta().base()))throw new IOException("Conflict does not extend agreed peer frontier");
            var identity=new ReplicaIdentity(pair.vaultId(),pair.localReplica());
            var base=ancestors.manifest(frontier);
            var target=ReplicaTransaction.verify(tx,base);
            if(RevisionManifest.capture(vault,identity,null).equals(base))throw new IOException("No divergent local base");
            if(inbox.appliedReceipt(tx))throw new IOException("Operation already applied");
            rejectRetired(tx);
            var store=new ReplicaConflictStore(vault,identity,pair.peerReplica());
            // Check evidence limits before allocating archive blobs or invoking the source.
            store.checkAdmission(tx,base);
            ancestors.advance(tx,source);
            return store.preserve(tx,base,(p,r)->ancestors.content(base,p,r),(p,r)->ancestors.content(target,p,r));
        }
    }
    /** Conflict discovered after normal receive admission: preserve from complete private staging. */
    String preservePendingConflict(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            requireLane("in",tx);
            return preserveConflict(tx,(p,r,offset,length)->inbox.archiveChunk(tx,r,offset,length));
        }
    }
    Map<String,Object> conflict(String id)throws IOException{
        synchronized(vault){
            return new ReplicaConflictStore(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica()).load(id);
        }
    }
    List<String> conflicts()throws IOException{
        synchronized(vault){
            return new ReplicaConflictStore(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica()).ids();
        }
    }
    ReplicaConflictResolution.Preview previewConflict(String id,Map<String,ReplicaConflictResolution.Choice> choices)throws IOException{
        synchronized(vault){
            var body=conflict(id);
            if(!frontier().equals(s(body,"base")))throw new IOException("Conflict belongs to an older shared frontier");
            return new ReplicaConflictResolution(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica()).preview(id,choices);
        }
    }
    /** Explicit local application only. Outstanding operations must first be safely settled. */
    String applyLocalConflictResolution(String id,Map<String,ReplicaConflictResolution.Choice> choices,String previewDigest)throws IOException{
        synchronized(vault){
            var body=conflict(id);
            if(!frontier().equals(s(body,"base"))||!direction().equals("idle"))
                throw new IOException("Conflict application requires idle lane at original frontier");
            return new ReplicaConflictResolution(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica()).apply(id,choices,previewDigest);
        }
    }
    private void rejectRetired(ReplicaTransaction.Transaction tx)throws IOException{
        if(retirements.find(tx)!=null)throw new IOException("Operation durably retired; never replay");
    }
    /** Receiver-side explicit promise. Requires preserved conflict evidence and no committed application.
     * The caller must authenticate the peer before sending this promise over a transport.
     */
    ReplicaRetirement.Promise promiseRetirement(ReplicaTransaction.Transaction tx,String conflict)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(!pair.peerReplica().equals(tx.origin())||!pair.vaultId().equals(tx.delta().vaultId()))throw new IOException("Wrong incoming retirement origin");
            var old=retirements.find(tx);if(old!=null){if(!old.conflict().equals(conflict))throw new IOException("Retirement conflict identity changed");return old;}
            if(!s(row,"frontier").equals(tx.delta().base()))throw new IOException("Retirement not at shared frontier");
            var evidence=conflict(conflict);
            if(!tx.equals(ReplicaTransaction.decode(evidence.get("transaction"))))throw new IOException("Conflict evidence is for another operation");
            inbox.requireUnapplied(tx);
            var promise=ReplicaRetirement.Promise.of(tx,pair.localReplica(),conflict);
            retirements.persist(tx,promise);
            inbox.clearRetired(tx);reconcile();return promise;
        }
    }
    /** Sender-side retirement only after caller authenticates a matching receiver promise.
     * Pin the original outgoing target before clearing any staging. No frontier movement.
     */
    void retireOutgoing(ReplicaTransaction.Transaction tx,ReplicaRetirement.Promise authenticatedPromise)throws IOException{
        synchronized(vault){
            reconcile();
            if(!pair.localReplica().equals(tx.origin()))throw new IOException("Wrong outgoing retirement origin");
            authenticatedPromise.verify(tx,pair.peerReplica());
            var old=retirements.find(tx);
            if(old!=null){if(!old.equals(authenticatedPromise))throw new IOException("Retirement receipt mismatch");return;}
            requireLane("out",tx);
            ancestors.advance(tx,(p,r,offset,length)->outbox.chunk(tx,r,offset,length));
            retirements.persist(tx,authenticatedPromise);
            outbox.clearRetired(tx);reconcile();
        }
    }
    ReplicaRetirement.Promise retirement(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){return retirements.find(tx);}
    }
    /** Canonical settlement proposal for one or two durably retired operations.
     * A matching proposal is not itself authentication. Caller must verify the peer approval.
     */
    record Settlement(String vault,String base,String target,ReplicaRetirement.Promise first,ReplicaRetirement.Promise second){
        Settlement{
            ReplicaTransaction.uuid(vault);
            if(!ReplicaTransaction.hash(base)||!ReplicaTransaction.hash(target)||
               first==null||!first.vault().equals(vault)||!first.base().equals(base)||
               second!=null&&(!second.vault().equals(vault)||!second.base().equals(base)||
               !first.sender().equals(second.receiver())||!first.receiver().equals(second.sender())||
               first.sender().compareTo(second.sender())>=0||first.operation().equals(second.operation())))
                throw new IllegalArgumentException("Invalid opposing retirement settlement");
        }
        static Settlement of(String vault,String base,String target,ReplicaRetirement.Promise a,ReplicaRetirement.Promise b){
            if(b==null)return new Settlement(vault,base,target,a,null);
            return a.sender().compareTo(b.sender())<0?new Settlement(vault,base,target,a,b):new Settlement(vault,base,target,b,a);
        }
        Map<String,Object> json(){return obj("version",1,"vault",vault,"base",base,"target",target,"first",first.json(),"second",second==null?null:second.json());}
        String digest(){return PortableHost.sha256(stringify(json()));}
        static Settlement parse(Object raw)throws IOException{
            try{
                var m=map(raw);var p=new Settlement(s(m,"vault"),s(m,"base"),s(m,"target"),
                    ReplicaRetirement.Promise.parse(m.get("first")),m.get("second")==null?null:ReplicaRetirement.Promise.parse(m.get("second")));
                if(!stringify(p.json()).equals(stringify(raw)))throw new IOException("Invalid settlement encoding");
                return p;
            }catch(RuntimeException e){throw new IOException("Malformed settlement",e);}
        }
    }
    private void settlementScope(Settlement p)throws IOException{
        if(!p.vault().equals(pair.vaultId())||
           !Set.of(p.first().sender(),p.first().receiver()).equals(Set.of(pair.localReplica(),pair.peerReplica())))
            throw new IOException("Settlement belongs to another pair");
    }
    private Settlement settlement(Map<String,Object> row)throws IOException{
        var state=map(row.get("transaction"));
        if(!state.keySet().equals(Set.of("proposal","approved"))||!(state.get("approved") instanceof Boolean))
            throw new IOException("Malformed settlement intent");
        var p=Settlement.parse(state.get("proposal"));settlementScope(p);
        if(!p.base().equals(s(row,"frontier"))||!p.digest().equals(s(row,"digest")))throw new IOException("Settlement intent mismatch");
        return p;
    }
    /** Both replicas must independently reach the exact resolved target before voting.
     * Prepared votes are durable and irrevocable in this prototype; no ordinary transfer can race them.
     */
    Settlement prepareSettlement(ReplicaTransaction.Transaction local,ReplicaTransaction.Transaction incoming,
            String localConflict,RevisionManifest.Manifest resolved)throws IOException{
        synchronized(vault){
            var row=reconcile();
            if(!pair.localReplica().equals(local.origin())||!pair.peerReplica().equals(incoming.origin()))
                throw new IOException("Wrong settlement origins");
            var a=retirements.find(local);var b=retirements.find(incoming);
            if(a==null||b==null||!b.conflict().equals(localConflict))throw new IOException("Both operations must be durably retired");
            var evidence=conflict(localConflict);
            if(!incoming.equals(ReplicaTransaction.decode(evidence.get("transaction"))))throw new IOException("Wrong retained conflict");
            if(!resolved.full()||!resolved.vaultId().equals(pair.vaultId()))throw new IOException("Wrong resolved manifest scope");
            var proposal=Settlement.of(pair.vaultId(),local.delta().base(),resolved.digest(),a,b);settlementScope(proposal);
            return prepareResolved(row,proposal,resolved);
        }
    }
    /** A single retired operation suffices when the other side never queued its edits.
     * The receiver validates its preserved conflict; the sender validates the retained promise.
     * Both independently review and establish the full resolved contents before voting.
     */
    Settlement prepareOneSidedSettlement(ReplicaTransaction.Transaction retired,
            RevisionManifest.Manifest resolved)throws IOException{
        synchronized(vault){
            var row=reconcile();var receipt=retirements.find(retired);
            if(receipt==null)throw new IOException("Operation has not been durably retired");
            if(pair.localReplica().equals(receipt.receiver())){
                var evidence=conflict(receipt.conflict());
                if(!retired.equals(ReplicaTransaction.decode(evidence.get("transaction"))))
                    throw new IOException("Wrong retained conflict");
            }else if(!pair.localReplica().equals(receipt.sender()))throw new IOException("Wrong retirement scope");
            if(!resolved.full()||!resolved.vaultId().equals(pair.vaultId()))throw new IOException("Wrong resolved manifest scope");
            var proposal=Settlement.of(pair.vaultId(),retired.delta().base(),resolved.digest(),receipt,null);
            settlementScope(proposal);
            return prepareResolved(row,proposal,resolved);
        }
    }
    private Settlement prepareResolved(Map<String,Object> row,Settlement proposal,RevisionManifest.Manifest resolved)throws IOException{
            if(row.get("last_settlement")!=null&&Settlement.parse(row.get("last_settlement")).equals(proposal))return proposal;
            if(s(row,"direction").equals("settle")){
                if(settlement(row).equals(proposal))return proposal;
                throw new IOException("Another settlement already prepared");
            }
            if(row.get("direction")!=null||!proposal.base().equals(s(row,"frontier")))throw new IOException("Settlement requires idle original frontier");
            // A fresh full scan, then verified content-addressed retention, before exposing the vote.
            var identity=new ReplicaIdentity(pair.vaultId(),pair.localReplica());
            if(!RevisionManifest.capture(vault,identity,null).equals(resolved))throw new IOException("Resolved target changed before approval");
            tombstones.preflight(proposal.digest(),ancestors.manifest(proposal.base()),resolved);
            ancestors.seed(resolved);
            row.put("direction","settle");row.put("transaction",obj("proposal",proposal.json(),"approved",false));
            row.put("digest",proposal.digest());save(row);return proposal;
    }
    /** Only call with an authenticated peer's durable prepared vote for the exact proposal.
     * Once saved, the approval is sufficient to finish local checkpoint alignment after restart.
     */
    void approveSettlement(Settlement authenticatedPeerVote)throws IOException{approveSettlement(authenticatedPeerVote,()->{});}
    void approveSettlement(Settlement authenticatedPeerVote,Fault afterApproval)throws IOException{
        synchronized(vault){
            settlementScope(authenticatedPeerVote);var row=reconcile();
            if(row.get("last_settlement")!=null&&Settlement.parse(row.get("last_settlement")).equals(authenticatedPeerVote))return;
            if(!s(row,"direction").equals("settle")||!settlement(row).equals(authenticatedPeerVote))
                throw new IOException("Peer vote does not match prepared settlement");
            row.put("transaction",obj("proposal",authenticatedPeerVote.json(),"approved",true));save(row);
            afterApproval.afterSide();reconcile();
        }
    }
    /** Only a durable prepared or completed vote can be emitted by the authenticated caller. */
    boolean hasSettlementVote(Settlement expected)throws IOException{
        synchronized(vault){
            settlementScope(expected);var row=reconcile();
            if(row.get("last_settlement")!=null&&Settlement.parse(row.get("last_settlement")).equals(expected))return true;
            return s(row,"direction").equals("settle")&&settlement(row).equals(expected);
        }
    }
    Settlement lastSettlement()throws IOException{
        synchronized(vault){
            var row=reconcile();return row.get("last_settlement")==null?null:Settlement.parse(row.get("last_settlement"));
        }
    }
    /** Only immutable evidence from this configured peer. No live document or path lookup. */
    /** Choices refer to retained path IDs, never caller-supplied filesystem paths. */
    private Map<String,ReplicaConflictResolution.Choice> resolutionChoices(String id,List<Object> submitted)throws IOException{
        synchronized(vault){
            if(!conflicts().contains(id))throw new NoSuchFileException("Unknown conflict");
            var body=conflict(id);var paths=new TreeMap<String,String>();
            for(Object raw:list(body.get("paths"))){var row=map(raw);paths.put(s(row,"path_id"),s(row,"path"));}
            if(submitted.size()!=paths.size())throw new ApiRequests.Problem(400,"invalid_request","Every retained path requires a choice");
            var choices=new TreeMap<String,ReplicaConflictResolution.Choice>();
            for(Object raw:submitted){
                var row=map(raw);OxygenResources.keys(row,"path_id","side","text");
                String path=paths.get(OxygenResources.string(row,"path_id",64,false));
                if(path==null||choices.containsKey(path))throw OxygenResources.bad("Unknown or repeated path choice");
                var side=ReplicaConflictResolution.Side.valueOf(OxygenResources.string(row,"side",8,false));
                if(side!=ReplicaConflictResolution.Side.MERGED&&row.containsKey("text"))throw OxygenResources.bad("Only merged choice accepts text");
                var choice=side==ReplicaConflictResolution.Side.MERGED?
                    ReplicaConflictResolution.Choice.merge(OxygenResources.string(row,"text",OxygenResources.MAX_BODY,true)):ReplicaConflictResolution.Choice.take(side);
                choices.put(path,choice);
            }
            return choices;
        }
    }
    Map<String,Object> reviewResolution(String id,List<Object> submitted)throws IOException{
        synchronized(vault){
            var choices=resolutionChoices(id,submitted);
            var plan=previewConflict(id,choices);
            int added=0,edited=0,deleted=0;
            for(var e:plan.after().entrySet()){
                if(e.getValue()==null)deleted++;else if(plan.before().get(e.getKey())==null)added++;else edited++;
            }
            String lane=direction();
            return obj("conflict",id,"peer",pair.peerReplica(),"preview_digest",plan.digest(),"expected_local",plan.expectedLocal(),
                "target",plan.target(),"choices",choices.size(),"added",added,"edited",edited,"deleted",deleted,
                "direction",lane,"idle_lane",lane.equals("idle"),"applied",false,"peer_acknowledged",false);
        }
    }
    Map<String,Object> applyReviewedResolution(String id,List<Object> submitted,String digest)throws IOException{
        synchronized(vault){
            var choices=resolutionChoices(id,submitted);
            if(!direction().equals("idle"))throw new ApiRequests.Problem(409,"conflict","Retire outstanding operations before applying a resolution");
            var resolution=new ReplicaConflictResolution(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica());
            String prior=resolution.receipt(id,digest);
            if(!prior.equals("applied")){
                if(!prior.equals("missing"))throw new ApiRequests.Problem(409,"conflict","Prior resolution requires inspection");
                var plan=previewConflict(id,choices);
                if(!digest.equals(plan.digest()))throw new ApiRequests.Problem(409,"conflict","Preview changed");
            }
            String journal=applyLocalConflictResolution(id,choices,digest);
            return obj("conflict",id,"peer",pair.peerReplica(),"preview_digest",digest,"mutation_id",journal,
                "applied",true,"changed",!journal.equals("no-local-change"),"peer_acknowledged",false,"frontier",frontier());
        }
    }
    Map<String,Object> resolutionStatus(String id,String digest)throws IOException{
        synchronized(vault){
            if(!conflicts().contains(id))throw new NoSuchFileException("Unknown conflict");
            var resolution=new ReplicaConflictResolution(vault,new ReplicaIdentity(pair.vaultId(),pair.localReplica()),pair.peerReplica());
            return obj("conflict",id,"peer",pair.peerReplica(),"preview_digest",digest,
                "journal_state",resolution.receipt(id,digest),"frontier",frontier(),"direction",direction(),
                "peer_acknowledged",false);
        }
    }
    Map<String,Object> conflictReview(String id,int offset,int limit)throws IOException{
        synchronized(vault){
            if(!conflicts().contains(id))throw new NoSuchFileException("Unknown conflict");
            var body=conflict(id);
            var result=OxygenResources.page(list(body.get("paths")),offset,limit);
            result.put("conflict",id);result.put("peer",pair.peerReplica());
            result.put("base",s(body,"base"));result.put("local",s(body,"local"));result.put("incoming",s(body,"incoming"));
            result.put("case_collision_count",list(body.get("case_collisions")).size());
            return result;
        }
    }
    Map<String,Object> conflictPassage(String id,String pathId,String side,int offset,int limit)throws IOException{
        synchronized(vault){
            if(!Set.of("base","local","incoming").contains(side)||!ReplicaTransaction.hash(pathId)||offset<0||limit<2||limit>16000)
                throw new IllegalArgumentException("Invalid conflict passage");
            if(!conflicts().contains(id))throw new NoSuchFileException("Unknown conflict");
            var body=conflict(id);
            for(Object raw:list(body.get("paths"))){
                var row=map(raw);if(!pathId.equals(s(row,"path_id")))continue;
                var result=obj("conflict",id,"peer",pair.peerReplica(),"path_id",pathId,"path",s(row,"path"),"side",side);
                if(row.get(side)==null){
                    if(offset!=0)throw new IllegalArgumentException("Absent revision has no passage");
                    result.putAll(obj("present",false,"revision",null,"text",null,"start",0,"end",0,"total",0,"next_offset",null));
                    return result;
                }
                var rev=map(row.get(side));String text=s(map(body.get("content")),s(rev,"sha256"));
                if(offset>text.length()||offset<text.length()&&Character.isLowSurrogate(text.charAt(offset)))
                    throw new IllegalArgumentException("Invalid passage boundary");
                int end=(int)Math.min(text.length(),(long)offset+limit);
                if(end<text.length()&&Character.isLowSurrogate(text.charAt(end)))end--;
                result.putAll(obj("present",true,"revision",rev,"text",text.substring(offset,end),"start",offset,"end",end,
                    "total",text.length(),"next_offset",end<text.length()?end:null));
                return result;
            }
            throw new NoSuchFileException("Unknown conflict path");
        }
    }
    Map<String,Object> tombstoneRecord(String transition)throws IOException{return tombstones.load(transition);}
    RevisionManifest.Manifest commonAncestor()throws IOException{
        synchronized(vault){return ancestors.manifest(s(reconcile(),"frontier"));}
    }
    byte[] ancestorContent(RevisionManifest.Manifest ancestor,String path,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){return ancestors.content(ancestor,path,rev);}
    }
    String frontier()throws IOException{synchronized(vault){return s(reconcile(),"frontier");}}
    String direction()throws IOException{synchronized(vault){return s(reconcile(),"direction","idle");}}
    ReplicaTransaction.Transaction pending()throws IOException{
        synchronized(vault){var row=reconcile();return row.get("transaction")==null||s(row,"direction").equals("settle")?null:ReplicaTransaction.decode(row.get("transaction"));}
    }
}
