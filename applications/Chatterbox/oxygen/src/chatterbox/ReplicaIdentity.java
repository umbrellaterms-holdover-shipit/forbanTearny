package chatterbox;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Logical vault identity travels only in an intentional replica seed. Replica bindings are machine-local. */
record ReplicaIdentity(String vaultId,String replicaId){
    private static final String LOGICAL="vault-identity.json";
    private static final int VERSION=1;
    ReplicaIdentity{uuid(vaultId);uuid(replicaId);if(vaultId.equals(replicaId))throw new IllegalArgumentException("Identity collision");}
    private static String uuid(String id){
        if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException("Invalid identity");
        return id;
    }
    private static String newId(){return UUID.randomUUID().toString();}
    private static Path logical(Vault vault)throws IOException{
        if(Files.isSymbolicLink(vault.meta)||!vault.meta.toRealPath().startsWith(vault.root))throw new IOException("Unsafe vault metadata");
        return regular(vault.meta.resolve(LOGICAL));
    }
    private static Path regular(Path path)throws IOException{
        if(Files.exists(path,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unsafe identity file");
        return path;
    }
    private static Map<String,Object> record(Path p,Set<String> keys)throws IOException{
        try{
            if(Files.size(p)>16384)throw new IOException("Oversized identity record");
            var data=read(p);
            if(!data.keySet().equals(keys)||n(data,"version",0)!=VERSION)throw new IOException("Unsupported identity record");
            return data;
        }catch(RuntimeException ex){throw new IOException("Invalid identity record",ex);}
    }
    private static String logicalId(Path p)throws IOException{
        try{return uuid(s(record(p,Set.of("version","vault_id")),"vault_id"));}
        catch(RuntimeException ex){throw new IOException("Invalid logical vault identity",ex);}
    }
    private static Path registry(Vault vault,Path profile)throws IOException{
        // Canonical machine profile, never inside vault. Reject a linked registry itself.
        if(profile.toAbsolutePath().normalize().startsWith(vault.root))throw new IOException("Replica registry must be outside vault");
        Files.createDirectories(profile);
        Path machine=profile.toRealPath();
        if(machine.startsWith(vault.root))throw new IOException("Replica registry must be outside vault");
        Path dir=machine.resolve("replicas");
        if(Files.isSymbolicLink(dir))throw new IOException("Linked replica registry");
        Files.createDirectories(dir);return dir;
    }
    /** Caller holds the exclusive physical VaultLease before opening/creating identity. */
    static synchronized ReplicaIdentity open(Vault vault,Path profile)throws IOException{
        Path file=logical(vault),dir=registry(vault,profile);
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            // A missing header at an already-bound path is loss of identity, not a fresh vault.
            try(var bindings=Files.newDirectoryStream(dir,"*.json")){
                for(Path prior:bindings){
                    var row=record(regular(prior),Set.of("version","vault_id","replica_id","root"));
                    if(vault.root.toString().equals(s(row,"root")))throw new IOException("Missing logical vault identity at an existing replica binding; restore metadata explicitly");
                }
            }
            write(file,obj("version",VERSION,"vault_id",newId()));
        }
        String id=logicalId(file);
        Path binding=regular(dir.resolve(id+".json")),lock=regular(dir.resolve(id+".lock"));
        // The logical ID's machine binding must also serialize across distinct physical copies.
        try(var channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            var held=channel.lock()){
            if(!Files.exists(binding,LinkOption.NOFOLLOW_LINKS)){
                var identity=new ReplicaIdentity(id,newId());
                write(binding,obj("version",VERSION,"vault_id",id,"replica_id",identity.replicaId,"root",vault.root.toString()));
                return identity;
            }
            var row=record(binding,Set.of("version","vault_id","replica_id","root"));
            try{
                if(!id.equals(s(row,"vault_id")))throw new IOException("Replica binding belongs to another vault");
                if(!vault.root.toString().equals(s(row,"root")))throw new IOException("This logical vault is bound to another path in this profile; explicit relocation or independent profile required");
                return new ReplicaIdentity(id,s(row,"replica_id"));
            }catch(IllegalArgumentException ex){throw new IOException("Invalid replica binding",ex);}
        }
    }
    /** Explicit relocation, never automatic copy adoption. Caller holds the destination lease. */
    static synchronized ReplicaIdentity relocate(Vault vault,Path profile,Path oldRoot)throws IOException{
        String id=logicalId(logical(vault));Path dir=registry(vault,profile);
        Path binding=regular(dir.resolve(id+".json")),lock=regular(dir.resolve(id+".lock"));
        try(var channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            var held=channel.lock()){
            var row=record(binding,Set.of("version","vault_id","replica_id","root"));
            Path old=oldRoot.toAbsolutePath().normalize();
            if(!id.equals(s(row,"vault_id"))||!old.toString().equals(s(row,"root"))||!Files.notExists(old,LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Relocation requires matching prior path and absent original");
            ReplicaIdentity identity;
            try{identity=new ReplicaIdentity(id,s(row,"replica_id"));}catch(RuntimeException ex){throw new IOException("Invalid replica binding",ex);}
            row.put("root",vault.root.toString());write(binding,row);return identity;
        }
    }
    /** Intentional visible-knowledge seed only, before the destination has booted.
     * No event logs, receipts or execution ownership are inherited. Caller holds destination lease.
     * The common base is NOT verified by this identity operation.
     */
    static void seed(Vault vault,String logicalId)throws IOException{
        try{uuid(logicalId);}catch(RuntimeException ex){throw new IOException("Invalid seed vault ID",ex);}
        Path file=logical(vault);
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)||Files.exists(vault.meta.resolve("semantic-events"),LinkOption.NOFOLLOW_LINKS)
            ||Files.exists(vault.meta.resolve("state.json"),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Only an uninitialized replica may adopt a logical ID");
        try(var entries=Files.newDirectoryStream(vault.meta)){
            for(Path entry:entries)if(!entry.getFileName().toString().equals("oxygen.lock"))
                throw new IOException("Replica seed requires fresh metadata, not copied operational state");
        }
        write(file,obj("version",VERSION,"vault_id",logicalId));
    }
    Map<String,Object> json(){return obj("version",VERSION,"vault_id",vaultId,"replica_id",replicaId);}
    /** Pairing candidate, not an authorization or a verified manifest. No transfer starts here. */
    record PairingCandidate(String vaultId,String localReplica,String peerReplica,String localStream,String peerStream,String commonBase){
        PairingCandidate{
            uuid(vaultId);uuid(localReplica);uuid(peerReplica);uuid(localStream);uuid(peerStream);
            if(localReplica.equals(peerReplica)||localStream.equals(peerStream)||!commonBase.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Pairing requires different replicas/streams and an explicit base digest");
        }
        Map<String,Object> json(){return obj("version",VERSION,"vault_id",vaultId,"local_replica",localReplica,"peer_replica",peerReplica,
            "local_stream",localStream,"peer_stream",peerStream,"common_base",commonBase,"state","unverified");}
    }
    PairingCandidate propose(ReplicaIdentity peer,String localStream,String peerStream,String localBase,String peerBase)throws IOException{
        if(!vaultId.equals(peer.vaultId)||!Objects.equals(localBase,peerBase))
            throw new IOException("Pairing requires the same logical vault and agreed common base");
        try{return new PairingCandidate(vaultId,replicaId,peer.replicaId,localStream,peerStream,localBase);}
        catch(RuntimeException ex){throw new IOException("Unsafe pairing candidate",ex);}
    }
}
