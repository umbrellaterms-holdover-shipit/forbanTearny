package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static chatterbox.Json.*;

/** Private content-addressed common ancestors. Retention is fail-closed; no implicit eviction. */
final class ReplicaAncestorStore {
    static final long DEFAULT_QUOTA=512L*1024*1024,MAX_MANIFEST=32L*1024*1024;
    private final Vault vault;private final ReplicaIdentity identity;private final Path root,manifests,blobs;private final long quota;
    interface Source{RevisionManifest.Chunk read(String path,RevisionManifest.Revision revision,long offset,int length)throws IOException;}
    ReplicaAncestorStore(Vault v,ReplicaIdentity id,String peer)throws IOException{this(v,id,peer,DEFAULT_QUOTA);}
    ReplicaAncestorStore(Vault v,ReplicaIdentity id,String peer,long quota)throws IOException{
        ReplicaTransaction.uuid(peer);if(peer.equals(id.replicaId())||quota<0)throw new IOException("Invalid ancestor scope");
        vault=v;identity=id;this.quota=quota;
        root=safe(v.meta.resolve("replication-ancestors").resolve(peer));
        manifests=safe(root.resolve("manifests"));blobs=safe(root.resolve("blobs"));
    }
    private Path safe(Path p)throws IOException{
        for(Path q=p;!q.equals(vault.root);q=q.getParent())if(Files.isSymbolicLink(q))throw new IOException("Linked ancestor storage");
        return p;
    }
    private Path manifestFile(String digest)throws IOException{
        if(!ReplicaTransaction.hash(digest))throw new IOException("Invalid ancestor digest");
        return safe(manifests.resolve(digest+".json"));
    }
    private Path blob(RevisionManifest.Revision r)throws IOException{return safe(blobs.resolve(r.sha256()+"-"+r.bytes()+".blob"));}
    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static String hex(byte[] bytes){
        var s=new StringBuilder();for(byte b:bytes){int v=b&255;s.append("0123456789abcdef".charAt(v>>>4)).append("0123456789abcdef".charAt(v&15));}return s.toString();
    }
    private long used()throws IOException{
        long total=0;
        for(Path dir:List.of(manifests,blobs)){
            if(!Files.exists(safe(dir),LinkOption.NOFOLLOW_LINKS))continue;
            try(var files=Files.newDirectoryStream(dir)){
                for(Path p:files){
                    if(!Files.isRegularFile(safe(p),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected ancestor storage entry");
                    long size=Files.size(p);if(size>quota-total)throw new IOException("Ancestor quota exceeded");total+=size;
                }
            }
        }
        return total;
    }
    private boolean present(RevisionManifest.Revision rev)throws IOException{
        Path p=blob(rev);
        if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return false;
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Invalid archived blob");
        return true;
    }
    RevisionManifest.Manifest manifest(String digest)throws IOException{
        synchronized(vault){
            Path p=manifestFile(digest);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_MANIFEST)throw new IOException("Missing agreed ancestor manifest");
            try{
                var m=RevisionManifest.Manifest.parse(read(p));
                if(!m.full()||!identity.vaultId().equals(m.vaultId())||!digest.equals(m.digest()))throw new IOException("Ancestor manifest integrity failure");
                return m;
            }catch(RuntimeException e){throw new IOException("Malformed ancestor manifest",e);}
        }
    }
    private void pin(RevisionManifest.Manifest target,Source source)throws IOException{
        if(!target.full()||!identity.vaultId().equals(target.vaultId()))throw new IOException("Wrong ancestor scope");
        Path file=manifestFile(target.digest());
        byte[] metadata=stringify(target.json()).getBytes(StandardCharsets.UTF_8);
        if(metadata.length>MAX_MANIFEST)throw new IOException("Ancestor manifest exceeds limit");
        boolean recorded=Files.exists(file,LinkOption.NOFOLLOW_LINKS);
        if(recorded&&!manifest(target.digest()).equals(target))throw new IOException("Ancestor digest collision");
        var missing=new LinkedHashMap<RevisionManifest.Revision,String>();
        for(var e:target.entries().entrySet())if(!present(e.getValue()))missing.putIfAbsent(e.getValue(),e.getKey());
        long remaining=quota-used();
        if(!recorded){if(metadata.length>remaining)throw new IOException("Ancestor quota exceeded");remaining-=metadata.length;}
        for(var r:missing.keySet()){if(r.bytes()>remaining)throw new IOException("Ancestor quota exceeded");remaining-=r.bytes();}
        Files.createDirectories(safe(blobs));
        for(var e:missing.entrySet())writeBlob(e.getValue(),e.getKey(),source);
        if(!recorded)write(file,target.json());
    }
    private void writeBlob(String path,RevisionManifest.Revision rev,Source source)throws IOException{
        Path temp=Files.createTempFile(blobs,".ancestor-",".tmp");
        try{
            var hash=digest();long offset=0;
            try(var out=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                while(offset<rev.bytes()){
                    int length=(int)Math.min(RevisionManifest.MAX_CHUNK,rev.bytes()-offset);
                    var chunk=source.read(path,rev,offset,length);byte[] bytes=chunk.data();
                    if(chunk.offset()!=offset||bytes.length==0||bytes.length>length)throw new IOException("Bad ancestor chunk range");
                    hash.update(bytes);var buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())out.write(buffer);
                    offset+=bytes.length;
                }
                out.force(true);
            }
            if(!hex(hash.digest()).equals(rev.sha256()))throw new IOException("Ancestor blob hash mismatch");
            Files.move(temp,blob(rev),StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temp);}
    }
    /** Bootstrap only from the actual agreed live manifest. Stream a single pass per source file. */
    void seed(RevisionManifest.Manifest expected)throws IOException{
        synchronized(vault){
            if(!RevisionManifest.capture(vault,identity,null).equals(expected))throw new IOException("Ancestor seed no longer matches live vault");
            pin(expected,(path,rev,offset,length)->{
                Path p=vault.path(path);byte[] bytes=new byte[length];
                try(var in=FileChannel.open(p,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
                    if(in.size()!=rev.bytes())throw new IOException("Ancestor seed changed");
                    in.position(offset);var buf=ByteBuffer.wrap(bytes);while(buf.hasRemaining())if(in.read(buf)<0)throw new EOFException("Truncated ancestor source");
                }
                return new RevisionManifest.Chunk(offset,bytes,PortableHost.sha256(bytes));
            });
            if(!RevisionManifest.capture(vault,identity,null).equals(expected))throw new IOException("Ancestor seed changed during capture");
        }
    }
    /** Pin the next candidate before its acknowledgement/commit. Unchanged blobs are reused. */
    void advance(ReplicaTransaction.Transaction tx,Source source)throws IOException{
        synchronized(vault){
            var base=manifest(tx.delta().base());var target=ReplicaTransaction.verify(tx,base);
            var changed=new HashSet<RevisionManifest.Revision>();
            for(var c:tx.delta().changes())if(c.after()!=null)changed.add(c.after());
            pin(target,(path,rev,offset,length)->{
                if(!changed.contains(rev))throw new IOException("Missing unchanged ancestor blob; repair required");
                return source.read(path,rev,offset,length);
            });
        }
    }
    byte[] content(RevisionManifest.Manifest ancestor,String path,RevisionManifest.Revision rev)throws IOException{
        synchronized(vault){
            if(!manifest(ancestor.digest()).equals(ancestor)||!rev.equals(ancestor.entries().get(path))||
               rev.bytes()>ReplicaConflictStore.MAX_CONTENT||!present(rev))throw new IOException("Revision not retained in ancestor");
            byte[] bytes=Files.readAllBytes(blob(rev));
            if(bytes.length!=rev.bytes()||!PortableHost.sha256(bytes).equals(rev.sha256()))throw new IOException("Corrupt archived revision");
            return bytes;
        }
    }
}
