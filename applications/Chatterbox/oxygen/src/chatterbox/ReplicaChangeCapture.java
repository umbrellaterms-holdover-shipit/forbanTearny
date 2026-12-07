package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Explicit local scan/capture cursor. No watcher thread, networking or automatic application. */
final class ReplicaChangeCapture {
    private static final long MAX_RECORD=32L*1024*1024;
    private final Vault vault;private final ReplicaIdentity identity;private final ReplicaCoordinator coordinator;
    private final Path file;
    private ReplicaChangeCapture(Vault v,ReplicaIdentity id,ReplicaCoordinator lane,String peer)throws IOException{
        ReplicaTransaction.uuid(peer);vault=v;identity=id;coordinator=lane;
        if(!peer.equals(lane.peerReplica())||!id.replicaId().equals(lane.localReplica())||!id.vaultId().equals(lane.vaultId()))
            throw new IOException("Capture identity mismatch");
        file=v.meta.resolve("replication-capture").resolve(peer+".json");safe();
    }
    private void safe()throws IOException{
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked capture cursor");
    }
    static ReplicaChangeCapture initialize(Vault v,ReplicaIdentity id,ReplicaCoordinator lane,String peer)throws IOException{
        synchronized(v){
            var capture=new ReplicaChangeCapture(v,id,lane,peer);
            if(Files.exists(capture.file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Capture cursor exists");
            var base=RevisionManifest.capture(v,id,null);
            if(!lane.direction().equals("idle")||!base.digest().equals(lane.frontier()))throw new IOException("Capture initialization requires clean agreed base");
            capture.save(obj("version",1,"vault",id.vaultId(),"replica",id.replicaId(),"peer",peer,
                "base",base.json(),"marks",v.mutations.replicationMarks(),"pending",null));
            return capture;
        }
    }
    static void resumeEnrollment(Vault v,ReplicaIdentity id,ReplicaCoordinator lane,String peer,RevisionManifest.Manifest base)throws IOException{
        synchronized(v){
            var capture=new ReplicaChangeCapture(v,id,lane,peer);
            if(!Files.exists(capture.file,LinkOption.NOFOLLOW_LINKS)){initialize(v,id,lane,peer);return;}
            var row=capture.load();
            if(row.get("pending")!=null||!capture.manifest(row.get("base")).equals(base)||
                !marks(row.get("marks")).equals(v.mutations.replicationMarks()))throw new IOException("Pending enrollment capture changed");
        }
    }
    static ReplicaChangeCapture open(Vault v,ReplicaIdentity id,ReplicaCoordinator lane,String peer)throws IOException{
        synchronized(v){var capture=new ReplicaChangeCapture(v,id,lane,peer);capture.load();return capture;}
    }
    private Map<String,Object> load()throws IOException{
        safe();if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_RECORD)throw new IOException("Invalid capture cursor");
        try{
            var row=read(file);
            if(!row.keySet().equals(Set.of("version","vault","replica","peer","base","marks","pending"))||n(row,"version",0)!=1||
               !s(row,"vault").equals(identity.vaultId())||!s(row,"replica").equals(identity.replicaId())||!s(row,"peer").equals(coordinator.peerReplica()))
                throw new IOException("Capture cursor identity mismatch");
            manifest(row.get("base"));marks(row.get("marks"));
            if(row.get("pending")!=null){
                var p=map(row.get("pending"));
                if(!p.keySet().equals(Set.of("transaction","target","marks","kind"))&&!p.keySet().equals(Set.of("transaction","target","marks","kind","source")))throw new IOException("Invalid pending capture");
                var tx=ReplicaTransaction.decode(p.get("transaction"));var target=manifest(p.get("target"));
                if(!tx.origin().equals(identity.replicaId())||!ReplicaTransaction.verify(tx,manifest(row.get("base"))).equals(target)||
                   !Set.of("journal","undo","observed","historical-forward","historical-undo").contains(s(p,"kind"))||
                   s(p,"kind").startsWith("historical-")&&!ReplicaTransaction.journalId(s(p,"source")))throw new IOException("Pending capture mismatch");
                marks(p.get("marks"));
            }
            return row;
        }catch(RuntimeException e){throw new IOException("Corrupt capture cursor",e);}
    }
    private RevisionManifest.Manifest manifest(Object raw)throws IOException{
        var m=RevisionManifest.Manifest.parse(map(raw));
        if(!m.full()||!m.vaultId().equals(identity.vaultId()))throw new IOException("Capture requires full local manifest");
        return m;
    }
    private static Map<String,Object> marks(Object raw)throws IOException{
        var m=map(raw);
        if(m.size()>RevisionManifest.MAX_ENTRIES)throw new IOException("Journal inventory exceeds limit");
        for(var e:m.entrySet())if(!ReplicaTransaction.journalId(e.getKey())||!(e.getValue() instanceof String state)||
            !Set.of("applied","undone","rolled_back").contains(state))throw new IOException("Invalid journal mark");
        return m;
    }
    private void save(Map<String,Object> row)throws IOException{
        safe();marks(row.get("marks"));if(row.get("pending")!=null)marks(map(row.get("pending")).get("marks"));
        if(stringify(row).getBytes(StandardCharsets.UTF_8).length>MAX_RECORD)throw new IOException("Capture cursor exceeds limit");
        write(file,row);
    }
    /** Advance only for a completed captured outgoing operation, or explicit clean reanchor below. */
    private Map<String,Object> reconcile()throws IOException{
        var row=load();var base=manifest(row.get("base"));
        if(row.get("pending")!=null){
            var p=map(row.get("pending"));var tx=ReplicaTransaction.decode(p.get("transaction"));
            if(coordinator.retirement(tx)!=null)throw new IOException("Retired capture requires explicit settlement reanchor");
            if(coordinator.direction().equals("idle")&&coordinator.frontier().equals(tx.delta().target())){
                if(!coordinator.acknowledgedOutgoing(tx))throw new IOException("Capture target is not an exact outgoing acknowledgement");
                row.put("base",p.get("target"));row.put("marks",p.get("marks"));row.put("pending",null);save(row);
            }else if(!coordinator.frontier().equals(base.digest()))throw new IOException("Capture frontier changed unexpectedly");
        }else if(!coordinator.frontier().equals(base.digest()))throw new IOException("Capture requires clean reanchor after other synchronization");
        return row;
    }
    /** After an incoming transaction, adopt a clean verified frontier only; never skip unsent local edits. */
    void reanchor()throws IOException{
        synchronized(vault){reanchor(coordinator.frontier());}
    }
    /** Pin the exact reviewed frontier rather than adopting a newer checkpoint. */
    void reanchor(String expectedFrontier)throws IOException{
        synchronized(vault){
            if(!ReplicaTransaction.hash(expectedFrontier)||!expectedFrontier.equals(coordinator.frontier()))
                throw new IOException("Reviewed reanchor frontier changed");
            var row=load();var local=RevisionManifest.capture(vault,identity,null);
            if(row.get("pending")!=null||!coordinator.direction().equals("idle")||!local.digest().equals(coordinator.frontier()))
                throw new IOException("Cannot reanchor dirty or active capture");
            row.put("base",local.json());row.put("marks",vault.mutations.replicationMarks());save(row);
        }
    }
    /** Explicitly adopt a completed shared conflict settlement. A retired pending intent
     * is discarded only when covered by that settlement; never absorb newer unsynchronized edits.
     */
    void reanchorSettlement(String approvedDigest)throws IOException{
        synchronized(vault){
            var row=load();var settlement=coordinator.lastSettlement();
            if(settlement==null||!settlement.digest().equals(approvedDigest)||
               !coordinator.direction().equals("idle")||!coordinator.frontier().equals(settlement.target()))
                throw new IOException("No matching completed settlement");
            var local=RevisionManifest.capture(vault,identity,null);
            if(!local.digest().equals(settlement.target()))throw new IOException("Dirty post-settlement vault; cannot reanchor");
            var prior=manifest(row.get("base"));
            if(!prior.digest().equals(settlement.base())&&!prior.digest().equals(settlement.target()))
                throw new IOException("Capture base not covered by settlement");
            if(row.get("pending")!=null){
                var p=map(row.get("pending"));var tx=ReplicaTransaction.decode(p.get("transaction"));
                var retired=coordinator.retirement(tx);
                if(retired==null||!retired.equals(settlement.first())&&!retired.equals(settlement.second()))
                    throw new IOException("Capture intent not retired by settlement");
            }
            row.put("base",local.json());row.put("marks",vault.mutations.replicationMarks());row.put("pending",null);save(row);
        }
    }
    ReplicaTransaction.Transaction poll()throws IOException{return poll(false);}
    /** Explicit permission to sequence disjoint external content edits after verified journal operations.
     * This is a chosen reconciliation order, not a claim about external edit timestamps. */
    ReplicaTransaction.Transaction poll(boolean allowIndependentExternalEdits)throws IOException{
        synchronized(vault){
            var row=reconcile();var base=manifest(row.get("base"));
            if(row.get("pending")!=null){
                var p=map(row.get("pending"));var tx=ReplicaTransaction.decode(p.get("transaction"));
                var queued=coordinator.pending();
                if(queued!=null){if(!queued.equals(tx)||!coordinator.direction().equals("out"))throw new IOException("Unexpected pending lane");return queued;}
                // A crash after intent publication but before enqueue may be retried only with original exact bytes.
                return queue(tx,base,manifest(p.get("target")),s(p,"kind"),s(p,"source"));
            }
            if(!coordinator.direction().equals("idle"))throw new IOException("Capture requires idle lane");
            var target=RevisionManifest.capture(vault,identity,null);
            var old=marks(row.get("marks"));var now=marks(vault.mutations.replicationMarks());
            if(!now.keySet().containsAll(old.keySet()))throw new IOException("Journal history removed");
            var transitions=new ArrayList<String>();
            for(var e:now.entrySet())if(!Objects.equals(old.get(e.getKey()),e.getValue())&&!e.getValue().equals("rolled_back"))transitions.add(e.getKey());
            if(target.equals(base)&&transitions.isEmpty()){
                row.put("marks",now);save(row);return null;
            }
            ReplicaTransaction.Transaction tx;String kind,source="";var advanced=new TreeMap<String,Object>(now);
            if(transitions.isEmpty()){
                var delta=RevisionManifest.delta(base,target,Set.of());
                tx=new ReplicaTransaction.Transaction(identity.replicaId(),MutationService.newId(),delta);kind="observed";
            }else{
                var ordered=new TreeMap<Long,MutationService.OrderedOperation>();
                boolean legacy=false;
                for(String id:transitions){
                    String prior=(String)old.get(id),state=(String)now.get(id);
                    var steps=new ArrayList<Boolean>();
                    if(prior==null&&state.equals("applied"))steps.add(false);
                    else if(prior==null&&state.equals("undone")){steps.add(false);steps.add(true);}
                    else if("applied".equals(prior)&&state.equals("undone"))steps.add(true);
                    else throw new IOException("Ambiguous journal transition");
                    for(boolean undo:steps){
                        long order;
                        try{order=vault.mutations.historicalOrder(id,undo);}
                        catch(IOException missing){
                            if(transitions.size()!=1||steps.size()!=1)throw missing;
                            legacy=true;continue;
                        }
                        if(ordered.putIfAbsent(order,new MutationService.OrderedOperation(order,id,undo))!=null)
                            throw new IOException("Duplicate mutation order");
                    }
                }
                if(legacy){
                    String id=transitions.get(0);
                    if("undone".equals(now.get(id))){tx=vault.mutations.replicationUndo(id,identity,base,target);kind="undo";}
                    else{tx=vault.mutations.replicationTransaction(id,identity,base,target);kind="journal";}
                }else{
                    var simulated=base;MutationService.ReplicationStep first=null;MutationService.OrderedOperation firstOp=null;
                    var dependencies=new HashSet<String>();boolean structural=false;
                    for(var op:ordered.values()){
                        var step=vault.mutations.historicalStep(op.journal(),op.undo(),identity,simulated);
                        if(first==null){first=step;firstOp=op;}
                        var delta=step.transaction().delta();
                        dependencies.addAll(delta.readSet().keySet());
                        if(delta.changes().size()!=1||delta.changes().stream().anyMatch(ch->ch.before()==null||ch.after()==null))structural=true;
                        simulated=step.target();
                    }
                    if(first==null)throw new IOException("No ordered journal operation");
                    if(!simulated.equals(target)){
                        if(!allowIndependentExternalEdits||structural)throw new IOException("Ordered journal backlog does not account for live changes; structural or multi-note changes require explicit reconciliation");
                        // Never infer ordering of overlapping changes, unknown read dependencies or inventory changes.
                        var remainder=RevisionManifest.delta(simulated,target,Set.of());
                        for(var change:remainder.changes()){
                            if(change.before()==null||change.after()==null||dependencies.contains(change.path()))
                                throw new IOException("External changes overlap journal dependencies or alter inventory");
                        }
                    }
                    tx=first.transaction();target=first.target();source=firstOp.journal();
                    kind=firstOp.undo()?"historical-undo":"historical-forward";
                    advanced.clear();advanced.putAll(old);
                    for(var e:now.entrySet())if(e.getValue().equals("rolled_back"))advanced.put(e.getKey(),e.getValue());
                    advanced.put(source,firstOp.undo()?"undone":"applied");
                }
            }
            coordinator.preflightOutgoing(tx);
            row.put("pending",obj("transaction",tx.json(),"target",target.json(),"marks",advanced,"kind",kind,"source",source));save(row);
            return queue(tx,base,target,kind,source);
        }
    }
    private ReplicaTransaction.Transaction queue(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base,RevisionManifest.Manifest target,String kind,String source)throws IOException{
        if(kind.startsWith("historical-"))return coordinator.enqueueHistorical(source,kind.equals("historical-undo"),tx,base,target);
        if(kind.equals("journal")){
            var queued=coordinator.enqueue(tx.journal(),base,target);
            if(!queued.equals(tx))throw new IOException("Journal capture mismatch");
            return queued;
        }
        return coordinator.enqueueObserved(tx,base,target);
    }
    /** Clear an intent that never reached an outbox, not one with a potentially applied remote effect. */
    void discardUnqueuedIntent()throws IOException{
        synchronized(vault){
            var row=reconcile();if(row.get("pending")==null)return;
            if(!coordinator.direction().equals("idle")||!coordinator.frontier().equals(manifest(row.get("base")).digest()))
                throw new IOException("Cannot discard a queued capture");
            row.put("pending",null);save(row);
        }
    }
}
