package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Durable three-way evidence outside active notes. No merge, acknowledgement, or write authorization. */
final class ReplicaConflictStore {
    static final long MAX_CONTENT=16L*1024*1024,MAX_RECORD=48L*1024*1024,MAX_STORE=128L*1024*1024;
    static final int MAX_RECORDS=256,MAX_PATHS=2048;
    private final Vault vault;private final ReplicaIdentity identity;private final String peer;private final Path dir;
    interface Content {byte[] read(String path,RevisionManifest.Revision revision)throws IOException;}
    ReplicaConflictStore(Vault vault,ReplicaIdentity identity,String peer)throws IOException{
        ReplicaTransaction.uuid(peer);
        if(peer.equals(identity.replicaId()))throw new IOException("Cannot record self conflict");
        this.vault=vault;this.identity=identity;this.peer=peer;
        dir=safe(vault.meta.resolve("replication-conflicts").resolve(peer));
    }
    private Path safe(Path path)throws IOException{
        for(Path p=path;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked conflict storage");
        return path;
    }
    private Path file(String id)throws IOException{
        if(!ReplicaTransaction.hash(id))throw new IOException("Invalid conflict ID");
        return safe(dir.resolve(id+".json"));
    }
    static String classify(RevisionManifest.Revision base,RevisionManifest.Revision local,RevisionManifest.Revision remote,boolean dependency){
        if(Objects.equals(local,remote))return Objects.equals(base,local)?"unchanged":"same-change";
        if(Objects.equals(local,base))return "incoming-only";
        if(Objects.equals(remote,base))return dependency?"dependency-changed":"local-only";
        if(base==null)return "add-add";
        if(local==null)return "local-delete-remote-edit";
        if(remote==null)return "local-edit-remote-delete";
        return "edit-edit";
    }
    private static Map<String,Object> revision(RevisionManifest.Revision r){return r==null?null:r.json();}
    private static String id(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest local){
        return PortableHost.sha256(stringify(arr(tx.operationId(),tx.digest(),local.digest())));
    }
    private static String verified(byte[] bytes,RevisionManifest.Revision rev)throws IOException{
        if(bytes==null||bytes.length!=rev.bytes()||!PortableHost.sha256(bytes).equals(rev.sha256()))
            throw new IOException("Missing or incorrect conflict revision");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
    private byte[] live(String path,RevisionManifest.Revision rev)throws IOException{
        Path p=vault.path(path);
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=rev.bytes())throw new IOException("Local conflict revision changed");
        return Files.readAllBytes(p);
    }
    private TreeSet<String> evidencePaths(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base,RevisionManifest.Manifest local){
        var paths=new TreeSet<String>(tx.delta().readSet().keySet());
        var union=new TreeSet<>(base.entries().keySet());union.addAll(local.entries().keySet());
        for(String p:union)if(!Objects.equals(base.entries().get(p),local.entries().get(p)))paths.add(p);
        return paths;
    }
    private void contentBudget(Set<String> paths,RevisionManifest.Manifest base,RevisionManifest.Manifest local,
            RevisionManifest.Manifest remote)throws IOException{
        if(paths.size()>MAX_PATHS)throw new IOException("Conflict path limit exceeded");
        long budget=0;
        for(String p:paths){
            for(var r:Arrays.asList(base.entries().get(p),local.entries().get(p),remote.entries().get(p))){
                if(r!=null){if(r.bytes()>MAX_CONTENT-budget)throw new IOException("Conflict content limit exceeded");budget+=r.bytes();}
            }
        }
    }
    void checkAdmission(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base)throws IOException{
        synchronized(vault){
            if(!peer.equals(tx.origin())||!identity.vaultId().equals(tx.delta().vaultId()))throw new IOException("Wrong conflict peer");
            var remote=ReplicaTransaction.verify(tx,base);var local=RevisionManifest.capture(vault,identity,null);
            if(local.equals(base))throw new IOException("No divergent local base");
            contentBudget(evidencePaths(tx,base,local),base,local,remote);
        }
    }
    List<String> ids()throws IOException{
        synchronized(vault){
            if(!Files.exists(safe(dir),LinkOption.NOFOLLOW_LINKS))return List.of();
            var result=new TreeSet<String>();
            try(var entries=Files.newDirectoryStream(dir)){
                for(Path p:entries){
                    String name=p.getFileName().toString();
                    if(!name.matches("[0-9a-f]{64}\\.json")||!Files.isRegularFile(safe(p),LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Unexpected conflict storage entry");
                    result.add(name.substring(0,64));
                    if(result.size()>MAX_RECORDS)throw new IOException("Conflict record limit exceeded");
                }
            }
            return List.copyOf(result);
        }
    }
    /** One transaction-wide record includes changed dependencies and unrelated divergent notes.
     * Base and incoming providers must be trusted verified revision sources, not arbitrary peer paths.
     */
    String preserve(ReplicaTransaction.Transaction tx,RevisionManifest.Manifest base,Content baseContent,Content remoteContent)throws IOException{
        synchronized(vault){
            if(!tx.origin().equals(peer)||!tx.delta().vaultId().equals(identity.vaultId()))throw new IOException("Conflict outside configured peer scope");
            var remote=ReplicaTransaction.verify(tx,base);
            var local=RevisionManifest.capture(vault,identity,null);
            if(local.equals(base))throw new IOException("No divergent local base");
            String id=id(tx,local);Path path=file(id);
            if(Files.exists(path,LinkOption.NOFOLLOW_LINKS)){load(id);return id;}
            var paths=evidencePaths(tx,base,local);contentBudget(paths,base,local,remote);
            var rows=new ArrayList<Object>();var content=new TreeMap<String,String>();
            for(String p:paths){
                var b=base.entries().get(p);var l=local.entries().get(p);var r=remote.entries().get(p);
                if(b!=null&&!content.containsKey(b.sha256())){
                    // Use the matching local or remote version when possible; otherwise require historical base bytes.
                    byte[] data=Objects.equals(b,l)?live(p,b):baseContent.read(p,b);
                    content.put(b.sha256(),verified(data,b));
                }
                if(l!=null&&!content.containsKey(l.sha256()))content.put(l.sha256(),verified(live(p,l),l));
                if(r!=null&&!content.containsKey(r.sha256()))content.put(r.sha256(),verified(Objects.equals(r,b)?baseContent.read(p,r):remoteContent.read(p,r),r));
                rows.add(obj("path",p,"path_id",RevisionManifest.pathId(p),"kind",classify(b,l,r,tx.delta().readSet().containsKey(p)),
                    "base",revision(b),"local",revision(l),"incoming",revision(r)));
            }
            // Record case collisions across potential combined inventory; never infer a rename or auto-merge.
            var all=new TreeSet<String>(local.entries().keySet());all.addAll(remote.entries().keySet());
            var names=new TreeMap<String,String>(String.CASE_INSENSITIVE_ORDER);var collisions=new ArrayList<Object>();
            for(String p:all){String prev=names.putIfAbsent(p,p);if(prev!=null&&!prev.equals(p))collisions.add(arr(prev,p));}
            if(!RevisionManifest.capture(vault,identity,null).equals(local))throw new IOException("Local manifest changed during preservation");
            var body=obj("version",1,"id",id,"vault",identity.vaultId(),"replica",identity.replicaId(),"peer",peer,
                "transaction",tx.json(),"base",base.digest(),"local",local.digest(),"incoming",remote.digest(),
                "paths",rows,"case_collisions",collisions,"content",content);
            var record=obj("body",body,"sha256",PortableHost.sha256(stringify(body)));
            long bytes=stringify(record).getBytes(StandardCharsets.UTF_8).length;
            if(bytes>MAX_RECORD)throw new IOException("Conflict record exceeds limit");
            long used=0;int count=0;
            if(Files.exists(dir,LinkOption.NOFOLLOW_LINKS)){
                try(var entries=Files.newDirectoryStream(dir)){
                    for(Path entry:entries){
                        if(!Files.isRegularFile(safe(entry),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected conflict storage entry");
                        long size=Files.size(entry);if(size>MAX_STORE-used)throw new IOException("Conflict storage exceeds quota");
                        used+=size;count++;
                    }
                }
            }
            if(count>=MAX_RECORDS||bytes>MAX_STORE-used)throw new IOException("Conflict store quota exceeded; explicit retention action required");
            write(path,record);return id;
        }
    }
    Map<String,Object> load(String id)throws IOException{
        synchronized(vault){
            Path path=file(id);
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>MAX_RECORD)throw new IOException("Invalid conflict record");
            try{
                var record=read(path);var body=map(record.get("body"));
                if(!record.keySet().equals(Set.of("body","sha256"))||!PortableHost.sha256(stringify(body)).equals(s(record,"sha256"))||
                   !body.keySet().equals(Set.of("version","id","vault","replica","peer","transaction","base","local","incoming","paths","case_collisions","content"))||
                   n(body,"version",0)!=1||!id.equals(s(body,"id"))||!identity.vaultId().equals(s(body,"vault"))||
                   !identity.replicaId().equals(s(body,"replica"))||!peer.equals(s(body,"peer")))throw new IOException("Conflict record identity or integrity failure");
                var tx=ReplicaTransaction.decode(body.get("transaction"));
                if(!peer.equals(tx.origin())||!identity.vaultId().equals(tx.delta().vaultId())||
                   !tx.delta().base().equals(s(body,"base"))||!tx.delta().target().equals(s(body,"incoming"))||
                   !ReplicaTransaction.hash(s(body,"local"))||
                   !id.equals(PortableHost.sha256(stringify(arr(tx.operationId(),tx.digest(),s(body,"local"))))))
                    throw new IOException("Conflict transaction mismatch");
                var content=map(body.get("content"));
                for(var e:content.entrySet()){
                    if(!(e.getValue() instanceof String text)||!PortableHost.sha256(text.getBytes(StandardCharsets.UTF_8)).equals(e.getKey()))
                        throw new IOException("Corrupt retained conflict content");
                }
                var rows=list(body.get("paths"));if(rows.size()>MAX_PATHS)throw new IOException("Too many conflict paths");
                var seen=new HashSet<String>();
                for(Object raw:rows){
                    var row=map(raw);String p=s(row,"path");
                    if(!seen.add(p)||!RevisionManifest.pathId(p).equals(s(row,"path_id")))throw new IOException("Invalid conflict path");
                    for(String side:List.of("base","local","incoming")){
                        if(!row.containsKey(side))throw new IOException("Missing conflict side");
                        if(row.get(side)!=null){
                            var r=map(row.get(side));Object size=r.get("bytes");Object text=content.get(s(r,"sha256"));
                            if(!(size instanceof Number n)||!(text instanceof String t)||t.getBytes(StandardCharsets.UTF_8).length!=n.longValue())
                                throw new IOException("Missing retained revision");
                        }
                    }
                }
                return body;
            }catch(RuntimeException e){throw new IOException("Malformed conflict record",e);}
        }
    }
}
