package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Durable negative receipt: a particular receiver promises never to apply an operation.
 * Authentication of the peer and its receipt is a transport responsibility, not a hash property.
 */
final class ReplicaRetirement {
    static final long MAX_RECORD=8192,MAX_BYTES=8L*1024*1024;
    private final Vault vault;private final ReplicaIdentity.PairingCandidate pair;private final Path directory;
    ReplicaRetirement(Vault v,ReplicaIdentity.PairingCandidate pair)throws IOException{
        vault=v;this.pair=pair;directory=safe(v.meta.resolve("replication-retirements").resolve(pair.peerReplica()));
    }
    record Promise(String vault,String sender,String receiver,String operation,String digest,String base,String target,String conflict){
        Promise{
            ReplicaTransaction.uuid(vault);ReplicaTransaction.uuid(sender);ReplicaTransaction.uuid(receiver);
            if(sender.equals(receiver)||!ReplicaTransaction.hash(operation)||!ReplicaTransaction.hash(digest)||
                !ReplicaTransaction.hash(base)||!ReplicaTransaction.hash(target)||!ReplicaTransaction.hash(conflict))
                throw new IllegalArgumentException("Invalid retirement promise");
        }
        Map<String,Object> json(){return obj("version",1,"vault",vault,"sender",sender,"receiver",receiver,
            "operation",operation,"digest",digest,"base",base,"target",target,"conflict",conflict);}
        String fingerprint(){return PortableHost.sha256(stringify(json()));}
        static Promise parse(Object raw)throws IOException{
            try{
                var m=map(raw);
                var p=new Promise(s(m,"vault"),s(m,"sender"),s(m,"receiver"),s(m,"operation"),s(m,"digest"),s(m,"base"),s(m,"target"),s(m,"conflict"));
                if(!stringify(p.json()).equals(stringify(raw)))throw new IOException("Noncanonical retirement promise");
                return p;
            }catch(RuntimeException e){throw new IOException("Invalid retirement promise",e);}
        }
        static Promise of(ReplicaTransaction.Transaction tx,String receiver,String conflict){
            return new Promise(tx.delta().vaultId(),tx.origin(),receiver,tx.operationId(),tx.digest(),tx.delta().base(),tx.delta().target(),conflict);
        }
        void verify(ReplicaTransaction.Transaction tx,String receiver)throws IOException{
            if(!equals(of(tx,receiver,conflict)))throw new IOException("Retirement promise does not match operation");
        }
    }
    private Path safe(Path p)throws IOException{
        for(Path q=p;!q.equals(vault.root);q=q.getParent())if(Files.isSymbolicLink(q))throw new IOException("Linked retirement storage");
        return p;
    }
    private Path file(String operation)throws IOException{
        if(!ReplicaTransaction.hash(operation))throw new IOException("Invalid operation identity");
        return safe(directory.resolve(operation+".json"));
    }
    private void scope(Promise p)throws IOException{
        if(!p.vault().equals(pair.vaultId())||
           !(p.sender().equals(pair.localReplica())&&p.receiver().equals(pair.peerReplica())||
             p.sender().equals(pair.peerReplica())&&p.receiver().equals(pair.localReplica())))
            throw new IOException("Retirement promise outside configured pair");
    }
    Promise find(ReplicaTransaction.Transaction tx)throws IOException{
        synchronized(vault){
            Path f=file(tx.operationId());if(!Files.exists(f,LinkOption.NOFOLLOW_LINKS))return null;
            if(!Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)||Files.size(f)>MAX_RECORD)throw new IOException("Invalid retirement record");
            try{
                var record=read(f);var p=Promise.parse(record.get("promise"));scope(p);
                if(!record.keySet().equals(Set.of("promise","sha256"))||
                   !PortableHost.sha256(stringify(p.json())).equals(s(record,"sha256")))throw new IOException("Retirement record checksum mismatch");
                p.verify(tx,tx.origin().equals(pair.localReplica())?pair.peerReplica():pair.localReplica());return p;
            }catch(RuntimeException e){throw new IOException("Malformed retirement record",e);}
        }
    }
    void persist(ReplicaTransaction.Transaction tx,Promise p)throws IOException{
        synchronized(vault){
            scope(p);p.verify(tx,tx.origin().equals(pair.localReplica())?pair.peerReplica():pair.localReplica());
            var old=find(tx);if(old!=null){if(!old.equals(p))throw new IOException("Retirement identity already used");return;}
            var record=obj("promise",p.json(),"sha256",PortableHost.sha256(stringify(p.json())));
            long size=stringify(record).getBytes(StandardCharsets.UTF_8).length,total=0;
            if(Files.exists(safe(directory),LinkOption.NOFOLLOW_LINKS)){
                try(var files=Files.newDirectoryStream(directory)){
                    for(Path f:files){
                        if(!Files.isRegularFile(safe(f),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected retirement storage");
                        long len=Files.size(f);if(len>MAX_BYTES-total)throw new IOException("Retirement quota exceeded");total+=len;
                    }
                }
            }
            if(size>MAX_BYTES-total||size>MAX_RECORD)throw new IOException("Retirement quota exceeded");
            write(file(tx.operationId()),record);
        }
    }
}
