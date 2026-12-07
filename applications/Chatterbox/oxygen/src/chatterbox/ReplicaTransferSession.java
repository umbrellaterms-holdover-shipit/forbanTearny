package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.*;
import static chatterbox.Json.*;

/** Fresh mutually authenticated connection for exactly one reviewed operation.
 * Transport must supply confidentiality and enforce frame bounds before allocation.
 * No sockets, vault mutations, automatic retries or fallback. */
final class ReplicaTransferSession implements AutoCloseable {
    static final long MAX_ALLOWANCE=128L*1024*1024;
    static final int MAX_HELLO=512;
    private static final String VERSION="oxygen-transfer-v1";
    private static final Set<String> SEND=Set.of("operation-offer","delta-page","blob-chunk","apply-request");
    private static final Set<String> RECEIVE=Set.of("admission","blob-offset","applied-receipt");
    record Scope(String vault,String origin,String journal,String base,String target,String operation,String digest,int rows){
        Scope{
            ReplicaTransaction.uuid(vault);ReplicaTransaction.uuid(origin);
            if(journal==null||journal.length()>128||!ReplicaTransaction.journalId(journal)||
                !ReplicaTransaction.hash(base)||!ReplicaTransaction.hash(target)||base.equals(target)||
                !ReplicaTransaction.hash(operation)||!ReplicaTransaction.hash(digest)||rows<2||rows>ReplicaTransaction.MAX_ROWS||
                !operation.equals(PortableHost.sha256(stringify(arr(vault,origin,journal)))))
                throw new IllegalArgumentException("Invalid operation scope");
        }
        static Scope of(ReplicaTransaction.Transaction tx){
            var d=tx.delta();return new Scope(d.vaultId(),tx.origin(),tx.journal(),d.base(),d.target(),tx.operationId(),tx.digest(),d.changes().size()+d.readSet().size());
        }
        Map<String,Object> json(){return obj("vault",vault,"origin",origin,"journal",journal,"base",base,"target",target,
            "operation",operation,"digest",digest,"rows",rows);}
        String fingerprint(){return PortableHost.sha256(stringify(json()));}
        ReplicaTransaction.Assembly assembly(){return new ReplicaTransaction.Assembly(origin,vault,journal,base,target,digest,operation,rows);}
        boolean matches(ReplicaTransaction.Transaction tx){return equals(of(tx));}
    }
    enum Purpose { TRANSFER, CONFLICT, RETIREMENT, SETTLEMENT }
    private final Purpose purpose;
    private final String reviewedDigest;
    private final String binding;
    private final ReplicaIdentity.PairingCandidate pair;
    private final Scope scope;
    private final boolean sender;
    private final long allowance;
    private final String nonce,hello;
    private final byte[] credential;
    private String transcript;
    private byte[] handshakeKey;
    private long used,limit;
    private boolean localHello,localProof,remoteProof,closed;
    private ReplicaProtocol.Session session;

    /** Explicit local allowance decision. Production keys come only from active enrollment. */
    static ReplicaTransferSession begin(ReplicaEnrollmentStore store,ReplicaIdentity.PairingCandidate pair,Scope reviewed,long allowance)throws IOException{
        return beginBound(store,pair,reviewed,allowance,Purpose.TRANSFER,reviewed.fingerprint());
    }
    static ReplicaTransferSession beginConflict(ReplicaEnrollmentStore store,ReplicaIdentity.PairingCandidate pair,
            Scope reviewed,long allowance)throws IOException{
        return beginBound(store,pair,reviewed,allowance,Purpose.CONFLICT,reviewed.fingerprint());
    }
    static ReplicaTransferSession beginNegotiation(ReplicaEnrollmentStore store,ReplicaIdentity.PairingCandidate pair,
            Scope anchor,Purpose purpose,String reviewedDigest,long allowance)throws IOException{
        if(purpose!=Purpose.RETIREMENT&&purpose!=Purpose.SETTLEMENT)throw new IOException("Invalid negotiation purpose");
        return beginBound(store,pair,anchor,allowance,purpose,reviewedDigest);
    }
    private static ReplicaTransferSession beginBound(ReplicaEnrollmentStore store,ReplicaIdentity.PairingCandidate pair,
            Scope reviewed,long allowance,Purpose purpose,String digest)throws IOException{
        byte[] key=store.activeKey(pair);
        try{return new ReplicaTransferSession(pair,reviewed,allowance,key,purpose,digest);}
        finally{Arrays.fill(key,(byte)0);}
    }
    private ReplicaTransferSession(ReplicaIdentity.PairingCandidate pair,Scope scope,long allowance,byte[] key,Purpose purpose,String digest)throws IOException{
        if(!pair.vaultId().equals(scope.vault())||!Set.of(pair.localReplica(),pair.peerReplica()).contains(scope.origin())||
            allowance<1||allowance>MAX_ALLOWANCE||key.length!=32)throw new IOException("Transfer outside approved pair or allowance");
        if(!ReplicaTransaction.hash(digest))throw new IOException("Invalid reviewed negotiation digest");
        this.purpose=purpose;reviewedDigest=digest;
        binding=purpose==Purpose.TRANSFER?scope.fingerprint():PortableHost.sha256(stringify(arr(purpose.name(),scope.fingerprint(),digest)));
        this.pair=pair;this.scope=scope;this.allowance=allowance;limit=allowance;
        sender=pair.localReplica().equals(scope.origin());credential=key.clone();
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);nonce=PortableHost.sha256(random);Arrays.fill(random,(byte)0);
        hello=prefix(pair.localReplica(),pair.peerReplica(),pair.localStream(),pair.peerStream())+allowance+"\n"+nonce;
    }
    private String prefix(String from,String to,String fromStream,String toStream){
        return VERSION+"\n"+pair.vaultId()+"\n"+from+"\n"+to+"\n"+fromStream+"\n"+toStream+"\n"+pair.commonBase()+"\n"+binding+"\n";
    }
    private void requireOpen()throws IOException{if(closed)throw new IOException("Transfer session closed");}
    private void charge(long bytes)throws IOException{
        requireOpen();if(bytes<0||bytes>limit-used){close();throw new IOException("Transfer allowance exhausted");}used+=bytes;
    }
    synchronized long remaining(){return closed?0:limit-used;}
    synchronized boolean ready(){return !closed&&session!=null;}
    synchronized byte[] hello()throws IOException{
        requireOpen();if(localHello)throw new IOException("Hello already sent");
        byte[] raw=hello.getBytes(StandardCharsets.US_ASCII);charge(raw.length);localHello=true;return raw;
    }
    synchronized void acceptHello(byte[] raw)throws IOException{
        requireOpen();
        try{
            if(transcript!=null||raw.length==0||raw.length>MAX_HELLO)throw new IOException("Unexpected transfer hello");
            charge(raw.length);
            String remote=new String(raw,StandardCharsets.US_ASCII),prefix=prefix(pair.peerReplica(),pair.localReplica(),pair.peerStream(),pair.localStream());
            if(!remote.startsWith(prefix))throw new IOException("Wrong transfer pair or operation");
            String[] tail=remote.substring(prefix.length()).split("\n",-1);
            if(tail.length!=2||!ReplicaTransaction.hash(tail[1])||nonce.equals(tail[1]))throw new IOException("Invalid transfer challenge");
            long peerLimit=Long.parseLong(tail[0]);
            if(peerLimit<1||peerLimit>MAX_ALLOWANCE||!Long.toString(peerLimit).equals(tail[0]))throw new IOException("Invalid peer allowance");
            limit=Math.min(allowance,peerLimit);
            if(used>limit)throw new IOException("Hello exceeded negotiated allowance");
            transcript=hello.compareTo(remote)<0?hello+"\n\n"+remote:remote+"\n\n"+hello;
            handshakeKey=mac(credential,"handshake",transcript);Arrays.fill(credential,(byte)0);
        }catch(IOException|RuntimeException ex){close();throw new IOException("Transfer hello refused",ex);}
    }
    private static byte[] mac(byte[] key,String purpose,String data){
        try{var m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));
            return m.doFinal((VERSION+"\n"+purpose+"\n"+data).getBytes(StandardCharsets.UTF_8));}
        catch(GeneralSecurityException ex){throw new IllegalStateException("HMAC unavailable",ex);}
    }
    private byte[] proof(String from,String to){return mac(handshakeKey,"peer-proof",from+"\n"+to+"\n"+transcript);}
    synchronized byte[] proof()throws IOException{
        requireOpen();if(!localHello||transcript==null||localProof)throw new IOException("Unexpected proof request");
        byte[] proof=proof(pair.localReplica(),pair.peerReplica());charge(proof.length);localProof=true;establish();return proof;
    }
    synchronized void acceptProof(byte[] raw)throws IOException{
        requireOpen();
        try{
            charge(raw.length);
            if(!localHello||transcript==null||remoteProof||raw.length!=32||!MessageDigest.isEqual(raw,proof(pair.peerReplica(),pair.localReplica())))
                throw new IOException("Peer authentication failed");
            remoteProof=true;establish();
        }catch(IOException|RuntimeException ex){close();throw new IOException("Transfer proof refused",ex);}
    }
    private void establish(){
        if(!localProof||!remoteProof)return;
        byte[] key=mac(handshakeKey,"frame-key",transcript),id=mac(handshakeKey,"session-id",transcript);
        try{
            var buf=ByteBuffer.wrap(id);session=new ReplicaProtocol.Session(pair,new UUID(buf.getLong(),buf.getLong()).toString(),key);
        }finally{Arrays.fill(key,(byte)0);Arrays.fill(id,(byte)0);Arrays.fill(handshakeKey,(byte)0);}
    }
    private boolean allowed(String kind,boolean outgoing){
        return switch(purpose){
            case TRANSFER -> (sender==outgoing?SEND:RECEIVE).contains(kind);
            case CONFLICT -> (sender==outgoing?Set.of("operation-offer","delta-page","blob-chunk"):Set.of("admission","blob-offset")).contains(kind);
            case RETIREMENT -> sender!=outgoing&&kind.equals("retirement-promise");
            case SETTLEMENT -> kind.equals("settlement-vote");
        };
    }
    synchronized byte[] seal(String kind,Map<String,Object> body)throws IOException{
        requireOpen();if(session==null||!allowed(kind,true))throw new IOException("Transfer frame not authorized");
        try{
            byte[] raw=session.seal(kind,obj("scope",binding,"body",body));charge(raw.length);return raw;
        }catch(IOException|RuntimeException ex){close();throw new IOException("Transfer send refused",ex);}
    }
    synchronized Map<String,Object> open(byte[] raw,String kind)throws IOException{
        requireOpen();
        try{
            charge(raw.length);
            if(session==null||!allowed(kind,false))throw new IOException("Transfer frame not authorized");
            var payload=session.open(raw,kind);
            if(!payload.keySet().equals(Set.of("scope","body"))||!binding.equals(s(payload,"scope")))
                throw new IOException("Wrong operation scope");
            return map(payload.get("body"));
        }catch(IOException|RuntimeException ex){close();throw new IOException("Transfer receive refused",ex);}
    }
    ReplicaIdentity.PairingCandidate pair(){return pair;}
    Scope scope(){return scope;}
    boolean sender(){return sender;}
    Purpose purpose(){return purpose;}
    String reviewedDigest(){return reviewedDigest;}
    @Override public synchronized void close(){
        closed=true;Arrays.fill(credential,(byte)0);
        if(handshakeKey!=null)Arrays.fill(handshakeKey,(byte)0);
        if(session!=null)session.close();
    }
}
