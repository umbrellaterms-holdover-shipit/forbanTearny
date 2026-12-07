package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Typed local transfer endpoints. Caller transports returned bytes after the call returns.
 * No network I/O, no automatic admission/application, no new journal or mutation authority.
 * Reconnect repeats the descriptor; durable inbox offsets and receipts are authoritative. */
final class ReplicaTransfer {
    static final int MAX_DESCRIPTOR_BYTES=8*1024*1024;
    private ReplicaTransfer(){}
    private enum Phase { NEW, DESCRIPTOR, REVIEW, PENDING, APPLY, APPLIED, DONE }
    private record Range(RevisionManifest.Revision revision,long offset,int length){}
    private static void require(boolean condition,String message)throws IOException{
        if(!condition)throw new IOException(message);
    }
    private static boolean exact(Object a,Object b){return stringify(a).equals(stringify(b));}
    private static long integer(Object raw)throws IOException{
        if(!(raw instanceof Long||raw instanceof Integer))throw new IOException("Expected integer");
        return ((Number)raw).longValue();
    }
    private static Set<RevisionManifest.Revision> revisions(ReplicaTransaction.Transaction tx){
        var result=new LinkedHashSet<RevisionManifest.Revision>();
        for(var change:tx.delta().changes())if(change.after()!=null)result.add(change.after());
        return Collections.unmodifiableSet(result);
    }
    private static Map<String,Object> receipt(ReplicaTransferSession.Scope scope){
        return obj("operation",scope.operation(),"digest",scope.digest(),"target",scope.target(),"state","applied");
    }
    private static Map<String,Object> rangeBody(Range range){
        return obj("revision",range.revision().json(),"offset",range.offset(),"length",range.length());
    }
    private static Range range(Map<String,Object> body,Set<RevisionManifest.Revision> wanted)throws IOException{
        require(body.keySet().equals(Set.of("revision","offset","length")),"Invalid range fields");
        RevisionManifest.Revision rev=null;
        for(var r:wanted)if(exact(r.json(),body.get("revision"))){rev=r;break;}
        long offset=integer(body.get("offset")),length=integer(body.get("length"));
        require(rev!=null&&offset>=0&&offset<rev.bytes()&&length>0&&length<=RevisionManifest.MAX_CHUNK&&length<=rev.bytes()-offset,"Invalid requested revision range");
        return new Range(rev,offset,(int)length);
    }
    private abstract static class Endpoint implements AutoCloseable{
        final ReplicaTransferSession session;
        final ReplicaCoordinator lane;
        final ReplicaTransferSession.Scope scope;
        Phase phase=Phase.NEW;
        Endpoint(ReplicaTransferSession session,ReplicaCoordinator lane,boolean sender)throws IOException{
            require(session.ready()&&(session.purpose()==ReplicaTransferSession.Purpose.TRANSFER||session.purpose()==ReplicaTransferSession.Purpose.CONFLICT)&&session.sender()==sender&&lane.matchesPair(session.pair()),"Wrong authenticated endpoint");
            this.session=session;this.lane=lane;scope=session.scope();
        }
        boolean evidence(){return session.purpose()==ReplicaTransferSession.Purpose.CONFLICT;}
        void phase(Phase expected)throws IOException{require(session.ready()&&phase==expected,"Unexpected transfer phase");}
        void review(String fingerprint)throws IOException{require(scope.fingerprint().equals(fingerprint),"Operation approval mismatch");}
        interface Step<T>{T run()throws IOException;}
        <T>T guarded(Step<T> step)throws IOException{
            try{return step.run();}
            catch(IOException|RuntimeException ex){close();throw new IOException("Transfer step refused; reconnect explicitly",ex);}
        }
        @Override public synchronized void close(){session.close();}
    }
    static final class Sender extends Endpoint{
        private final ReplicaTransaction.Transaction tx;
        private final ReplicaTransaction.Pages pages;
        private final Set<RevisionManifest.Revision> wanted;
        private int position,metadataBytes;
        Sender(ReplicaTransferSession session,ReplicaCoordinator lane,ReplicaTransaction.Transaction tx)throws IOException{
            super(session,lane,true);
            require(scope.matches(tx)&&lane.direction().equals("out")&&tx.equals(lane.pending()),"Exact outgoing operation must already be staged");
            ReplicaInbox.limits(tx);
            require(stringify(tx.json()).getBytes(StandardCharsets.UTF_8).length<=MAX_DESCRIPTOR_BYTES,"Descriptor too large");
            this.tx=tx;pages=new ReplicaTransaction.Pages(tx);wanted=revisions(tx);
        }
        synchronized byte[] offer()throws IOException{return guarded(()->{
            phase(Phase.NEW);byte[] raw=session.seal("operation-offer",scope.json());phase=Phase.DESCRIPTOR;return raw;
        });}
        synchronized boolean hasPage(){return phase==Phase.DESCRIPTOR&&position<scope.rows();}
        synchronized byte[] page()throws IOException{return guarded(()->{
            phase(Phase.DESCRIPTOR);var body=pages.page(position);
            int size=stringify(body).getBytes(StandardCharsets.UTF_8).length;
            require(size<=MAX_DESCRIPTOR_BYTES-metadataBytes,"Paged descriptor exceeds allowance");
            byte[] raw=session.seal("delta-page",body);
            position=n(body,"next",-1);metadataBytes+=size;
            if(position==scope.rows())phase=Phase.REVIEW;return raw;
        });}
        synchronized void admission(byte[] raw)throws IOException{guarded(()->{
            phase(Phase.REVIEW);var body=session.open(raw,"admission");
            require(body.keySet().equals(Set.of("state")),"Invalid admission");
            String state=s(body,"state");
            require(evidence()?state.equals("evidence"):Set.of("pending","applied").contains(state),"Unknown admission state");
            phase=state.equals("applied")?Phase.APPLIED:Phase.PENDING;return null;
        });}
        synchronized byte[] chunk(byte[] request)throws IOException{return guarded(()->{
            phase(Phase.PENDING);var range=range(session.open(request,"blob-offset"),wanted);
            var chunk=lane.chunk(tx,range.revision(),range.offset(),range.length());
            require(chunk.data().length==range.length(),"Unexpected staged chunk length");
            return session.seal("blob-chunk",ReplicaProtocol.encodeChunk(range.revision(),chunk));
        });}
        /** Separate sender action after all receiver-requested data has been sent. */
        synchronized byte[] requestApply(String approvedFingerprint)throws IOException{return guarded(()->{
            phase(Phase.PENDING);require(!evidence(),"Evidence is not application");review(approvedFingerprint);
            byte[] raw=session.seal("apply-request",scope.json());phase=Phase.APPLY;return raw;
        });}
        synchronized boolean receiptExpected(){return phase==Phase.APPLY||phase==Phase.APPLIED;}
        synchronized void acknowledge(byte[] raw)throws IOException{guarded(()->{
            require(session.ready()&&receiptExpected(),"No receipt expected");
            require(exact(receipt(scope),session.open(raw,"applied-receipt")),"Wrong application receipt");
            lane.acknowledge(tx,scope.operation(),scope.digest(),scope.target());
            phase=Phase.DONE;return null;
        });}
        synchronized boolean complete(){return phase==Phase.DONE;}
    }
    static final class Receiver extends Endpoint{
        private final ReplicaTransaction.Assembly assembly;
        private ReplicaTransaction.Transaction tx;
        private Set<RevisionManifest.Revision> wanted=Set.of();
        private Range awaiting;
        private final Map<RevisionManifest.Revision,byte[]> evidenceBytes=new LinkedHashMap<>();
        private final Map<RevisionManifest.Revision,Integer> evidenceOffsets=new HashMap<>();
        private int position,metadataBytes;
        Receiver(ReplicaTransferSession session,ReplicaCoordinator lane)throws IOException{
            super(session,lane,false);assembly=scope.assembly();
        }
        synchronized void offer(byte[] raw)throws IOException{guarded(()->{
            phase(Phase.NEW);require(exact(scope.json(),session.open(raw,"operation-offer")),"Wrong operation offer");
            phase=Phase.DESCRIPTOR;return null;
        });}
        synchronized void page(byte[] raw)throws IOException{guarded(()->{
            phase(Phase.DESCRIPTOR);var body=session.open(raw,"delta-page");
            int size=stringify(body).getBytes(StandardCharsets.UTF_8).length;
            require(size<=MAX_DESCRIPTOR_BYTES-metadataBytes,"Paged descriptor exceeds allowance");
            assembly.accept(body);metadataBytes+=size;position=n(body,"next",-1);
            if(position==scope.rows()){
                tx=assembly.finish();require(scope.matches(tx),"Descriptor does not match reviewed scope");ReplicaInbox.limits(tx);
                wanted=revisions(tx);phase=Phase.REVIEW;
            }
            return null;
        });}
        synchronized ReplicaTransaction.Transaction reviewedDescriptor()throws IOException{phase(Phase.REVIEW);return tx;}
        /** Local explicit admission, not an effect of receiving an offer or page. */
        synchronized byte[] admit(String approvedFingerprint)throws IOException{return guarded(()->{
            phase(Phase.REVIEW);review(approvedFingerprint);
            String state;
            if(evidence()){
                lane.checkConflictIntake(tx);long total=0;
                for(var rev:wanted){require(rev.bytes()<=ReplicaInbox.MAX_BYTES-total,"Evidence buffer limit exceeded");total+=rev.bytes();}
                state="evidence";
            }else{state=lane.accept(tx);require(Set.of("pending","applied").contains(state),"Unexpected lane admission");}
            byte[] raw=session.seal("admission",obj("state",state));
            phase=state.equals("applied")?Phase.APPLIED:Phase.PENDING;return raw;
        });}
        synchronized boolean alreadyApplied(){return phase==Phase.APPLIED;}
        /** Choose next missing range from the durable receiver checkpoint, not sender claims. */
        synchronized byte[] nextChunk()throws IOException{return guarded(()->{
            phase(Phase.PENDING);require(awaiting==null,"Chunk response outstanding");
            for(var rev:wanted){
                long offset=evidence()?evidenceOffsets.getOrDefault(rev,0):lane.incomingOffset(tx,rev);
                if(offset<rev.bytes()){
                    var next=new Range(rev,offset,(int)Math.min(RevisionManifest.MAX_CHUNK,rev.bytes()-offset));
                    byte[] raw=session.seal("blob-offset",rangeBody(next));awaiting=next;return raw;
                }
            }
            return null;
        });}
        synchronized void chunk(byte[] raw)throws IOException{guarded(()->{
            phase(Phase.PENDING);require(awaiting!=null,"Unrequested blob");
            var range=awaiting;
            var chunk=ReplicaProtocol.decodeChunk(session.open(raw,"blob-chunk"),range.revision(),range.offset());
            require(chunk.data().length==range.length(),"Wrong chunk extent");
            if(evidence()){
                var revision=range.revision();byte[] buffer=evidenceBytes.computeIfAbsent(revision,r->new byte[(int)r.bytes()]);
                int at=evidenceOffsets.getOrDefault(revision,0);require(at==range.offset(),"Evidence offset changed");
                byte[] data=chunk.data();System.arraycopy(data,0,buffer,at,data.length);evidenceOffsets.put(revision,at+data.length);
            }else lane.append(tx,range.revision(),chunk);awaiting=null;return null;
        });}
        synchronized void requestApply(byte[] raw)throws IOException{guarded(()->{
            phase(Phase.PENDING);require(!evidence()&&awaiting==null,"Application not authorized or chunk outstanding");
            require(exact(scope.json(),session.open(raw,"apply-request")),"Wrong apply request");
            for(var rev:wanted)require(lane.incomingOffset(tx,rev)==rev.bytes(),"Transfer incomplete");
            phase=Phase.APPLY;return null;
        });}
        /** Explicit local repair of a demonstrably corrupt full staged blob; no peer command or implicit retry. */
        synchronized void repairCorruptRevision(RevisionManifest.Revision revision,String approvedFingerprint)throws IOException{guarded(()->{
            phase(Phase.PENDING);require(!evidence(),"Evidence is not durable inbox staging");review(approvedFingerprint);
            require(awaiting==null&&wanted.contains(revision),"Unexpected repair revision");
            lane.resetCorrupt(tx,revision);return null;
        });}
        /** Only authenticated, complete, verified evidence enters durable history. No mutation or acknowledgement.
         * The callback is purely local memory; the peer is never called while the vault monitor is held. */
        synchronized String preserveEvidence(String approvedFingerprint)throws IOException{return guarded(()->{
            phase(Phase.PENDING);review(approvedFingerprint);require(evidence()&&awaiting==null,"No complete evidence session");
            for(var rev:wanted){
                require(evidenceOffsets.getOrDefault(rev,0)==rev.bytes(),"Evidence incomplete");
                byte[] bytes=evidenceBytes.getOrDefault(rev,new byte[0]);
                require(PortableHost.sha256(bytes).equals(rev.sha256()),"Evidence revision hash mismatch");
            }
            lane.checkConflictIntake(tx);
            String id=lane.preserveConflict(tx,(path,revision,offset,length)->{
                byte[] bytes=evidenceBytes.get(revision);
                require(bytes!=null&&offset>=0&&offset<bytes.length&&length>0&&length<=bytes.length-offset,"Unexpected evidence revision extent");
                byte[] data=Arrays.copyOfRange(bytes,(int)offset,(int)offset+length);
                return new RevisionManifest.Chunk(offset,data,PortableHost.sha256(data));
            });
            phase=Phase.DONE;clearEvidence();return id;
        });}
        private void clearEvidence(){for(byte[] bytes:evidenceBytes.values())Arrays.fill(bytes,(byte)0);evidenceBytes.clear();evidenceOffsets.clear();}
        @Override public synchronized void close(){clearEvidence();super.close();}
        /** The caller must separately approve application. Coordinator verifies full hashes and live base. */
        synchronized byte[] apply(String approvedFingerprint)throws IOException{return guarded(()->{
            phase(Phase.APPLY);review(approvedFingerprint);
            require(lane.apply(tx).equals("applied"),"Missing durable application receipt");
            phase=Phase.APPLIED;return existingReceipt();
        });}
        /** A reconnect can deliver an already-applied receipt without applying again. */
        synchronized byte[] existingReceipt()throws IOException{return guarded(()->{
            phase(Phase.APPLIED);byte[] raw=session.seal("applied-receipt",receipt(scope));phase=Phase.DONE;return raw;
        });}
    }
}
