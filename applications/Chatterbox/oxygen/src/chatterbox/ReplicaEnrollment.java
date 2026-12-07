package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Local enrollment handshake only. No network, credential storage, pairing writes or vault adoption.
 * A fresh high-entropy shared secret must be delivered separately by an authorized human. */
final class ReplicaEnrollment implements AutoCloseable {
    static final int MAX_OFFER=512;
    static final int MAX_MANIFEST=32*1024*1024;
    private static final String VERSION="oxygen-enrollment-v1";
    private final ReplicaIdentity identity;
    private final RevisionManifest.Manifest local;
    private final ReplicaProtocol.Pages pages;
    private final String stream,nonce,offer;
    private final byte[] secret;
    private ReplicaIdentity.PairingCandidate pair;
    private String transcript;
    private byte[] handshakeKey;
    private int sent,received;
    private boolean sentAll,receivedAll,approved,peerApproved,closed;

    private ReplicaEnrollment(ReplicaIdentity identity,String stream,RevisionManifest.Manifest local,byte[] secret)throws IOException{
        ReplicaTransaction.uuid(stream);
        if(secret.length!=32||!local.full()||!local.vaultId().equals(identity.vaultId()))
            throw new IOException("Enrollment requires a full same-vault manifest and a 256-bit shared secret");
        if(Json.stringify(local.json()).getBytes(StandardCharsets.UTF_8).length>MAX_MANIFEST)
            throw new IOException("Enrollment manifest exceeds metadata budget");
        this.identity=identity;this.stream=stream;this.local=local;this.secret=secret.clone();
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);
        nonce=hex(random);Arrays.fill(random,(byte)0);
        pages=new ReplicaProtocol.Pages(local);
        offer=VERSION+"\n"+identity.vaultId()+"\n"+identity.replicaId()+"\n"+stream+"\n"+local.digest()+"\n"+local.entries().size()+"\n"+nonce;
    }
    /** Caller owns the physical vault lease; capture is a local disk scan. */
    static ReplicaEnrollment begin(Vault vault,ReplicaIdentity identity,String stream,byte[] secret)throws IOException{
        return new ReplicaEnrollment(identity,stream,RevisionManifest.capture(vault,identity,null),secret);
    }
    static byte[] newSecret(){byte[] value=new byte[32];new SecureRandom().nextBytes(value);return value;}
    private void requireOpen()throws IOException{if(closed)throw new IOException("Enrollment is closed");}
    private void requirePeer()throws IOException{requireOpen();if(pair==null)throw new IOException("No peer offer accepted");}
    synchronized byte[] offer()throws IOException{requireOpen();return offer.getBytes(StandardCharsets.UTF_8);}
    /** The offer is untrusted, bounded and deliberately contains no key or note content. */
    synchronized void acceptOffer(byte[] raw)throws IOException{
        requireOpen();
        if(pair!=null||raw.length==0||raw.length>MAX_OFFER)throw new IOException("Unexpected enrollment offer");
        String remote=new String(raw,StandardCharsets.US_ASCII);
        String[] parts=remote.split("\n",-1);
        try{
            if(parts.length!=7||!VERSION.equals(parts[0])||!identity.vaultId().equals(parts[1])||
                !local.digest().equals(parts[4])||!Integer.toString(local.entries().size()).equals(parts[5])||
                !ReplicaTransaction.hash(parts[6])||nonce.equals(parts[6]))throw new IOException("Enrollment identity or common base mismatch");
            var other=new ReplicaIdentity(parts[1],parts[2]);
            var candidate=identity.propose(other,stream,parts[3],local.digest(),parts[4]);
            String agreed=offer.compareTo(remote)<0?offer+"\n\n"+remote:remote+"\n\n"+offer;
            byte[] derived=mac(secret,"enrollment-handshake",agreed);
            pair=candidate;transcript=agreed;handshakeKey=derived;
            Arrays.fill(secret,(byte)0);
        }catch(IllegalArgumentException ex){throw new IOException("Invalid enrollment offer",ex);}
    }
    private static byte[] mac(byte[] key,String purpose,String data){
        try{
            var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return mac.doFinal((VERSION+"\n"+purpose+"\n"+data).getBytes(StandardCharsets.UTF_8));
        }catch(GeneralSecurityException ex){throw new IllegalStateException("HMAC unavailable",ex);}
    }
    private static String hex(byte[] value){
        var out=new StringBuilder(value.length*2);for(byte b:value){int v=b&255;out.append("0123456789abcdef".charAt(v>>>4)).append("0123456789abcdef".charAt(v&15));}return out.toString();
    }
    /** Exact ordered full-manifest pages, authenticated and bound to the direction and transcript.
     * Receiver compares to independently captured local entries, not to a claimed digest.
     * No untrusted JSON is parsed or accumulated by the receiver. */
    private byte[] frame(int start,String from,String to)throws IOException{
        String body=Json.stringify(pages.page(start));
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        byte[] tag=mac(handshakeKey,"manifest-page",from+"\n"+to+"\n"+start+"\n"+body);
        if(bytes.length>ReplicaProtocol.MAX_FRAME-tag.length)throw new IOException("Enrollment page exceeds limit");
        byte[] raw=Arrays.copyOf(tag,tag.length+bytes.length);
        System.arraycopy(bytes,0,raw,tag.length,bytes.length);return raw;
    }
    synchronized boolean hasPageToSend()throws IOException{requirePeer();return !sentAll;}
    synchronized byte[] nextPage()throws IOException{
        requirePeer();if(sentAll)throw new IOException("Manifest already sent");
        byte[] result=frame(sent,pair.localReplica(),pair.peerReplica());
        sent=Json.n(pages.page(sent),"next",-1);sentAll=sent==local.entries().size();return result;
    }
    synchronized void acceptPage(byte[] raw)throws IOException{
        requirePeer();
        if(receivedAll||raw.length<32||raw.length>ReplicaProtocol.MAX_FRAME||
            !MessageDigest.isEqual(frame(received,pair.peerReplica(),pair.localReplica()),raw))
            throw new IOException("Manifest page authentication, contents or order mismatch");
        received=Json.n(pages.page(received),"next",-1);receivedAll=received==local.entries().size();
    }
    private void requireCompared()throws IOException{
        requirePeer();if(!sentAll||!receivedAll)throw new IOException("Full manifest exchange incomplete");
    }
    /** Display only after both complete manifests have been compared. Human compares both ends. */
    synchronized String fingerprint()throws IOException{
        requireCompared();return hex(mac(handshakeKey,"human-review",transcript));
    }
    private byte[] approval(String from,String to){return mac(handshakeKey,"human-approved",from+"\n"+to+"\n"+transcript);}
    synchronized byte[] approve(String reviewedFingerprint)throws IOException{
        requireCompared();
        if(!fingerprint().equals(reviewedFingerprint))throw new IOException("Reviewed fingerprint mismatch");
        approved=true;return approval(pair.localReplica(),pair.peerReplica());
    }
    synchronized void acceptApproval(byte[] proof)throws IOException{
        requireCompared();
        if(peerApproved||proof.length!=32||!MessageDigest.isEqual(proof,approval(pair.peerReplica(),pair.localReplica())))
            throw new IOException("Invalid or repeated peer approval");
        peerApproved=true;
    }
    /** One-shot result; caller must persist safely outside the vault before activation.
     * Finish performs a fresh local scan to reject intervening edits. */
    synchronized Result finish(Vault vault)throws IOException{
        requireCompared();if(!approved||!peerApproved)throw new IOException("Both human approvals are required");
        if(!local.equals(RevisionManifest.capture(vault,identity,null)))throw new IOException("Local base changed after enrollment review");
        var result=new Result(pair,mac(handshakeKey,"pair-credential",transcript),local);
        close();return result;
    }
    static final class Result implements AutoCloseable{
        private final ReplicaIdentity.PairingCandidate pair;
        private final byte[] key;
        private final RevisionManifest.Manifest base;
        private boolean closed;
        private Result(ReplicaIdentity.PairingCandidate pair,byte[] key,RevisionManifest.Manifest base){this.pair=pair;this.key=key;this.base=base;}
        ReplicaIdentity.PairingCandidate pair(){return pair;}
        RevisionManifest.Manifest base(){return base;}
        synchronized byte[] key()throws IOException{if(closed)throw new IOException("Enrollment result closed");return key.clone();}
        @Override public synchronized void close(){Arrays.fill(key,(byte)0);closed=true;}
    }
    @Override public synchronized void close(){
        Arrays.fill(secret,(byte)0);if(handshakeKey!=null)Arrays.fill(handshakeKey,(byte)0);closed=true;
    }
}
