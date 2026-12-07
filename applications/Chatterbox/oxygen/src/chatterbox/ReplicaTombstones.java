package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Immutable deletion history of agreed transitions, not a ban on deliberate path recreation. */
final class ReplicaTombstones {
    private static final long MAX_RECORD=8L*1024*1024,MAX_TOTAL=64L*1024*1024;
    private final Vault vault;private final ReplicaIdentity.PairingCandidate pair;private final Path dir;
    ReplicaTombstones(Vault v,ReplicaIdentity.PairingCandidate p)throws IOException{
        vault=v;pair=p;dir=safe(v.meta.resolve("replication-tombstones").resolve(p.peerReplica()));
    }
    private Path safe(Path p)throws IOException{
        for(Path q=p;!q.equals(vault.root);q=q.getParent())if(Files.isSymbolicLink(q))throw new IOException("Linked tombstone storage");
        return p;
    }
    private Path file(String transition)throws IOException{
        if(!ReplicaTransaction.hash(transition))throw new IOException("Invalid tombstone transition");
        return safe(dir.resolve(transition+".json"));
    }
    private Map<String,Object> body(String transition,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        if(!base.full()||!target.full()||!base.vaultId().equals(pair.vaultId())||!target.vaultId().equals(pair.vaultId()))
            throw new IOException("Wrong tombstone manifest scope");
        var rows=new ArrayList<Object>();
        for(var e:base.entries().entrySet())if(!target.entries().containsKey(e.getKey()))
            rows.add(obj("path",e.getKey(),"path_id",RevisionManifest.pathId(e.getKey()),"prior",e.getValue().json()));
        return obj("version",1,"vault",pair.vaultId(),"transition",transition,"base",base.digest(),"target",target.digest(),"deleted",rows);
    }
    private Map<String,Object> record(String transition,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        var body=body(transition,base,target);return obj("body",body,"sha256",PortableHost.sha256(stringify(body)));
    }
    /** Check available retention before any local application or approval. */
    void preflight(String transition,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            var record=record(transition,base,target);Path p=file(transition);
            if(list(map(record.get("body")).get("deleted")).isEmpty()){
                if(Files.exists(p,LinkOption.NOFOLLOW_LINKS))throw new IOException("Tombstone transition collision");return;
            }
            if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)){
                if(!stringify(load(transition)).equals(stringify(record.get("body"))))throw new IOException("Tombstone transition collision");return;
            }
            long size=stringify(record).getBytes(StandardCharsets.UTF_8).length,total=0;
            if(Files.exists(safe(dir),LinkOption.NOFOLLOW_LINKS))try(var files=Files.newDirectoryStream(dir)){
                for(Path f:files){
                    if(!Files.isRegularFile(safe(f),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected tombstone storage");
                    long n=Files.size(f);if(n>MAX_TOTAL-total)throw new IOException("Tombstone quota exhausted");total+=n;
                }
            }
            if(size>MAX_RECORD||size>MAX_TOTAL-total)throw new IOException("Tombstone quota exhausted; explicit maintenance required");
        }
    }
    /** Only after the applied receipt or approved settlement is durable, before frontier publication. */
    void retain(String transition,RevisionManifest.Manifest base,RevisionManifest.Manifest target)throws IOException{
        synchronized(vault){
            preflight(transition,base,target);var row=record(transition,base,target);
            if(list(map(row.get("body")).get("deleted")).isEmpty())return;
            Path p=file(transition);if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))write(p,row);
        }
    }
    Map<String,Object> load(String transition)throws IOException{
        synchronized(vault){
            Path p=file(transition);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_RECORD)throw new IOException("Missing tombstone record");
            try{
                var record=read(p);var body=map(record.get("body"));
                if(!record.keySet().equals(Set.of("body","sha256"))||!PortableHost.sha256(stringify(body)).equals(s(record,"sha256"))||
                   !body.keySet().equals(Set.of("version","vault","transition","base","target","deleted"))||
                   n(body,"version",0)!=1||!pair.vaultId().equals(s(body,"vault"))||!transition.equals(s(body,"transition"))||
                   !ReplicaTransaction.hash(s(body,"base"))||!ReplicaTransaction.hash(s(body,"target")))throw new IOException("Tombstone integrity failure");
                var seen=new TreeSet<String>();for(Object raw:list(body.get("deleted"))){
                    var row=map(raw);String path=s(row,"path");var rev=map(row.get("prior"));
                    if(!row.keySet().equals(Set.of("path","path_id","prior"))||!RevisionManifest.pathId(path).equals(s(row,"path_id"))||
                       !seen.add(path)||!rev.keySet().equals(Set.of("sha256","bytes"))||!ReplicaTransaction.hash(s(rev,"sha256"))||
                       !(rev.get("bytes") instanceof Long bytes)||bytes<0)throw new IOException("Invalid tombstone");
                }
                return body;
            }catch(RuntimeException e){throw new IOException("Malformed tombstone",e);}
        }
    }
}
