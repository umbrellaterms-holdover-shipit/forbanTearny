package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.*;
import static chatterbox.Json.*;

/** Bounded authenticated messages for an explicitly provisioned pair. Transport/enrollment are separate. */
final class ReplicaProtocol {
    static final int MAX_FRAME=1024*1024, MAX_PAGE=128;
    private static final Set<String> KINDS=Set.of("manifest-page","delta-page","blob-chunk","operation-offer","admission","blob-offset","apply-request","applied-receipt","retirement-promise","settlement-vote");
    private ReplicaProtocol(){}
    /** One fresh session per connection; one independent monotonic sequence per direction. */
    static final class Session implements AutoCloseable{
        private final ReplicaIdentity.PairingCandidate pair;
        private final String session;
        private final byte[] key;
        private long sent,received;private boolean closed;
        @Override public synchronized void close(){Arrays.fill(key,(byte)0);closed=true;}
        Session(ReplicaIdentity.PairingCandidate pair,String session,byte[] key){
            if(!UUID.fromString(session).toString().equals(session)||key.length!=32)
                throw new IllegalArgumentException("Expected fresh session UUID and 256-bit provisioned key");
            this.pair=Objects.requireNonNull(pair);this.session=session;this.key=key.clone();
        }
        private Map<String,Object> envelope(boolean outgoing,long seq,String kind,String body){
            return obj("version",1,"vault",pair.vaultId(),"session",session,"base",pair.commonBase(),
                "from",outgoing?pair.localReplica():pair.peerReplica(),"to",outgoing?pair.peerReplica():pair.localReplica(),
                "from_stream",outgoing?pair.localStream():pair.peerStream(),"to_stream",outgoing?pair.peerStream():pair.localStream(),
                "sequence",seq,"kind",kind,"body",body);
        }
        private String mac(byte[] data){
            try{
                Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
                return Base64.getEncoder().encodeToString(mac.doFinal(data));
            }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
        }
        synchronized byte[] seal(String kind,Map<String,Object> payload)throws IOException{
            if(closed||!KINDS.contains(kind)||sent==Long.MAX_VALUE)throw new IOException("Unsupported frame");
            String body=stringify(payload);var envelope=envelope(true,sent+1,kind,body);
            String canonical=stringify(envelope);
            byte[] raw=stringify(obj("message",canonical,"mac",mac(canonical.getBytes(StandardCharsets.UTF_8)))).getBytes(StandardCharsets.UTF_8);
            if(raw.length>MAX_FRAME)throw new IOException("Frame exceeds limit");
            sent++;return raw;
        }
        synchronized Map<String,Object> open(byte[] raw,String kind)throws IOException{
            if(closed||raw.length>MAX_FRAME||!KINDS.contains(kind)||received==Long.MAX_VALUE)throw new IOException("Invalid frame bounds");
            try{
                String wire=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();
                var wrapper=boundedObject(wire);
                if(!wrapper.keySet().equals(Set.of("message","mac"))||!wire.equals(stringify(wrapper)))throw new IOException("Noncanonical frame");
                String message=s(wrapper,"message"),signature=s(wrapper,"mac");
                if(!MessageDigest.isEqual(Base64.getDecoder().decode(signature),Base64.getDecoder().decode(mac(message.getBytes(StandardCharsets.UTF_8)))))
                    throw new IOException("Frame authentication failed");
                var header=boundedObject(message);String body=s(header,"body");
                if(!message.equals(stringify(envelope(false,received+1,kind,body))))
                    throw new IOException("Wrong session, peer, sequence or message kind");
                var payload=boundedObject(body);if(!body.equals(stringify(payload)))throw new IOException("Noncanonical body");
                received++;return payload;
            }catch(RuntimeException ex){throw new IOException("Invalid authenticated frame",ex);}
        }
    }
    /** Reject pathological nesting before recursive JSON parsing. */
    private static Map<String,Object> boundedObject(String text)throws IOException{
        boolean quoted=false,escaped=false;int depth=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(quoted){
                if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='"')quoted=false;
            }else if(c=='"')quoted=true;
            else if(c=='{'||c=='['){if(++depth>24)throw new IOException("Frame nesting exceeds limit");}
            else if(c=='}'||c==']'){if(--depth<0)throw new IOException("Invalid frame nesting");}
        }
        if(quoted||depth!=0)throw new IOException("Incomplete frame JSON");
        return map(parse(text));
    }
    /** Bounded ordered manifest pages. Capture once; reuse the immutable manifest during transfer. */
    static final class Pages{
        private final RevisionManifest.Manifest manifest;
        private final List<Map.Entry<String,RevisionManifest.Revision>> entries;
        private final String digest;
        Pages(RevisionManifest.Manifest manifest){
            this.manifest=manifest;entries=new ArrayList<>(manifest.entries().entrySet());digest=manifest.digest();
        }
        Map<String,Object> page(int start){
            if(start<0||start>entries.size()||(start==entries.size()&&start!=0))throw new IllegalArgumentException("Bad page cursor");
            var rows=new ArrayList<Object>();int end=start;
            // Bound the encoded row size as well as the count, leaving room for the signed envelope.
            int bytes=0;
            while(end<entries.size()&&rows.size()<MAX_PAGE){
                var e=entries.get(end);
                var row=obj("path",e.getKey(),"path_id",RevisionManifest.pathId(e.getKey()),"revision",e.getValue().json());
                int size=stringify(row).getBytes(StandardCharsets.UTF_8).length+1;
                if(bytes+size>MAX_FRAME/8&&!rows.isEmpty())break;
                bytes+=size;rows.add(row);end++;
            }
            return obj("version",1,"vault_id",manifest.vaultId(),"scope","visible-markdown","full",manifest.full(),
                "digest",digest,"total",entries.size(),"start",start,"next",end,"entries",rows);
        }
    }
    static final class Assembly{
        private final String vault,digest;private final boolean full;private final int total;
        private final TreeMap<String,RevisionManifest.Revision> entries=new TreeMap<>();
        private boolean complete;
        Assembly(String vault,String digest,boolean full,int total){
            if(!UUID.fromString(vault).toString().equals(vault)||!digest.matches("[0-9a-f]{64}")||
                total<0||total>RevisionManifest.MAX_ENTRIES)throw new IllegalArgumentException("Invalid manifest expectation");
            this.vault=vault;this.digest=digest;this.full=full;this.total=total;
        }
        void accept(Map<String,Object> page)throws IOException{
            try{
                if(complete||!page.keySet().equals(Set.of("version","vault_id","scope","full","digest","total","start","next","entries"))||
                   !exact(page.get("version"),1)||!vault.equals(s(page,"vault_id"))||!digest.equals(s(page,"digest"))||
                   !Objects.equals(page.get("full"),full)||!s(page,"scope").equals("visible-markdown")||
                   !exact(page.get("total"),total)||!exact(page.get("start"),entries.size()))
                    throw new IOException("Unexpected manifest page");
                var rows=list(page.get("entries"));int next=entries.size()+rows.size();
                if(rows.size()>MAX_PAGE||next>total||!exact(page.get("next"),next)||rows.isEmpty()&&total!=0)
                    throw new IOException("Invalid page range");
                var part=RevisionManifest.Manifest.parse(obj("version",1,"vault_id",vault,"scope","visible-markdown","full",full,"entries",rows));
                String last=entries.isEmpty()?null:entries.lastKey();
                for(Object item:rows){
                    String p=s(map(item),"path");if(last!=null&&last.compareTo(p)>=0)throw new IOException("Unordered manifest");
                    last=p;
                }
                if(next==total){
                    var all=new TreeMap<>(entries);all.putAll(part.entries());
                    if(!new RevisionManifest.Manifest(vault,full,all).digest().equals(digest))throw new IOException("Manifest digest mismatch");
                }
                entries.putAll(part.entries());complete=next==total;
            }catch(RuntimeException ex){throw new IOException("Invalid manifest page",ex);}
        }
        RevisionManifest.Manifest finish()throws IOException{
            if(!complete)throw new IOException("Incomplete manifest");
            return new RevisionManifest.Manifest(vault,full,entries);
        }
    }
    private static boolean exact(Object value,long n){return (value instanceof Long||value instanceof Integer)&&((Number)value).longValue()==n;}
    static Map<String,Object> encodeChunk(RevisionManifest.Revision revision,RevisionManifest.Chunk chunk){
        return obj("revision",revision.json(),"offset",chunk.offset(),"sha256",chunk.sha256(),"data",Base64.getEncoder().encodeToString(chunk.data()));
    }
    static RevisionManifest.Chunk decodeChunk(Map<String,Object> body,RevisionManifest.Revision expected,long offset)throws IOException{
        try{
            if(!body.keySet().equals(Set.of("revision","offset","sha256","data"))||!stringify(expected.json()).equals(stringify(body.get("revision")))||
               !exact(body.get("offset"),offset)||offset<0||offset>expected.bytes())throw new IOException("Unexpected blob revision or offset");
            String encoded=s(body,"data");if(encoded.length()>4*((RevisionManifest.MAX_CHUNK+2)/3))throw new IOException("Oversized chunk");
            byte[] data=Base64.getDecoder().decode(encoded);
            if(data.length>expected.bytes()-offset||data.length==0&&offset!=expected.bytes())throw new IOException("Invalid chunk extent");
            return new RevisionManifest.Chunk(offset,data,s(body,"sha256"));
        }catch(RuntimeException ex){throw new IOException("Invalid blob chunk",ex);}
    }
}
