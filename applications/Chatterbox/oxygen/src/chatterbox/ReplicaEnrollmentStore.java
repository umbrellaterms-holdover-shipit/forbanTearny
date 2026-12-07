package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.MessageDigest;
import java.util.*;
import static chatterbox.Json.*;

/** Explicit local enrollment activation. Caller owns the existing physical VaultLease.
 * Secrets stay in a machine profile outside the vault; pending enrollment is never a transport authority. */
final class ReplicaEnrollmentStore {
    private static final int MAX_RECORD=8192;
    private final Vault vault;
    private final ReplicaIdentity identity;
    private final String stream;
    private final Path directory;
    interface Fault {void after(String boundary)throws IOException;}
    private static final Fault NONE=boundary->{};

    ReplicaEnrollmentStore(Vault vault,ReplicaIdentity identity,String stream,Path profile)throws IOException{
        ReplicaTransaction.uuid(stream);this.vault=vault;this.identity=identity;this.stream=stream;
        Path requested=profile.toAbsolutePath().normalize();
        if(requested.startsWith(vault.root)||vault.root.startsWith(requested))throw new IOException("Pair credential profile must be separate from vault");
        Files.createDirectories(requested);
        Path canonical=requested.toRealPath();
        if(canonical.startsWith(vault.root)||vault.root.startsWith(canonical))throw new IOException("Pair credential profile must be separate from vault");
        directory=canonical.resolve("replica-credentials");
        if(!Files.exists(directory,LinkOption.NOFOLLOW_LINKS)){
            Files.createDirectory(directory);restrict(directory,true);
        }
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Unsafe pair credential directory");
        requirePrivate(directory,true);
    }
    private static Set<PosixFilePermission> permissions(boolean directory){
        return PosixFilePermissions.fromString(directory?"rwx------":"rw-------");
    }
    private static AclEntry ownerAcl(Path path,boolean directory)throws IOException{
        var builder=AclEntry.newBuilder().setType(AclEntryType.ALLOW)
            .setPrincipal(Files.getOwner(path,LinkOption.NOFOLLOW_LINKS)).setPermissions(EnumSet.allOf(AclEntryPermission.class));
        if(directory)builder.setFlags(AclEntryFlag.FILE_INHERIT,AclEntryFlag.DIRECTORY_INHERIT);
        return builder.build();
    }
    private static void restrict(Path path,boolean directory)throws IOException{
        var posix=Files.getFileAttributeView(path,PosixFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
        if(posix!=null){posix.setPermissions(permissions(directory));return;}
        var acl=Files.getFileAttributeView(path,AclFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
        if(acl!=null){acl.setAcl(List.of(ownerAcl(path,directory)));return;}
        throw new IOException("Platform cannot restrict pair credential storage");
    }
    private static void requirePrivate(Path path,boolean directory)throws IOException{
        var posix=Files.getFileAttributeView(path,PosixFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
        if(posix!=null){
            if(!permissions(directory).equals(posix.readAttributes().permissions()))throw new IOException("Pair credential permissions are not owner-only");
            return;
        }
        var acl=Files.getFileAttributeView(path,AclFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
        if(acl!=null){
            var owner=Files.getOwner(path,LinkOption.NOFOLLOW_LINKS);boolean allowed=false;
            for(var entry:acl.getAcl())if(entry.type()==AclEntryType.ALLOW){
                if(!owner.equals(entry.principal()))throw new IOException("Pair credential ACL is not owner-only");
                allowed=true;
            }
            if(!allowed)throw new IOException("Pair credential ACL is unavailable");return;
        }
        throw new IOException("Platform cannot verify pair credential privacy");
    }
    private Path credential(String peer)throws IOException{
        ReplicaTransaction.uuid(peer);
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Unsafe credential directory");
        requirePrivate(directory,true);
        return directory.resolve(identity.vaultId()+"-"+identity.replicaId()+"-"+peer+".json");
    }
    private static Path safe(Vault v,Path path)throws IOException{
        for(Path p=path;!p.equals(v.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked enrollment state");
        return path;
    }
    private static Path marker(Vault v,String peer)throws IOException{
        ReplicaTransaction.uuid(peer);return safe(v,v.meta.resolve("replication-enrollment").resolve(peer+".json"));
    }
    private static boolean exists(Path path){return Files.exists(path,LinkOption.NOFOLLOW_LINKS);}
    private static Map<String,Object> bounded(Path path)throws IOException{
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid enrollment record");
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX_RECORD+1);
            if(bytes.length>MAX_RECORD)throw new IOException("Enrollment record exceeds limit");
            return map(parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()));
        }catch(RuntimeException ex){throw new IOException("Invalid enrollment record",ex);}
    }
    private void scope(ReplicaIdentity.PairingCandidate pair)throws IOException{
        if(!pair.vaultId().equals(identity.vaultId())||!pair.localReplica().equals(identity.replicaId())||!pair.localStream().equals(stream))
            throw new IOException("Enrollment scope does not match selected replica");
    }
    private static ReplicaIdentity.PairingCandidate decodePair(Object raw)throws IOException{
        try{
            var p=map(raw);var pair=new ReplicaIdentity.PairingCandidate(s(p,"vault_id"),s(p,"local_replica"),s(p,"peer_replica"),s(p,"local_stream"),s(p,"peer_stream"),s(p,"common_base"));
            if(!stringify(pair.json()).equals(stringify(p)))throw new IOException("Invalid enrollment pair");
            return pair;
        }catch(RuntimeException ex){throw new IOException("Invalid enrollment pair",ex);}
    }
    private static String marksDigest(Vault v)throws IOException{return PortableHost.sha256(stringify(v.mutations.replicationMarks()));}
    private Map<String,Object> markerBody(ReplicaIdentity.PairingCandidate pair,byte[] key,String marks,String state){
        return obj("version",1,"pair",pair.json(),"key_commitment",PortableHost.sha256(key),"marks_digest",marks,"state",state);
    }
    private static Map<String,Object> checkedMarker(Vault v,ReplicaIdentity.PairingCandidate pair)throws IOException{
        var row=bounded(marker(v,pair.peerReplica()));
        if(!row.keySet().equals(Set.of("version","pair","key_commitment","marks_digest","state"))||
            !Long.valueOf(1).equals(row.get("version"))||!decodePair(row.get("pair")).equals(pair)||
            !ReplicaTransaction.hash(s(row,"key_commitment"))||!ReplicaTransaction.hash(s(row,"marks_digest"))||
            !Set.of("pending","active").contains(s(row,"state")))throw new IOException("Invalid enrollment marker");
        return row;
    }
    /** Legacy local prototype checkpoints without markers remain visible, not authenticated. */
    static boolean visible(Vault vault,ReplicaIdentity.PairingCandidate pair)throws IOException{
        Path file=marker(vault,pair.peerReplica());
        return !exists(file)||s(checkedMarker(vault,pair),"state").equals("active");
    }
    static void requirePending(Vault vault,ReplicaIdentity.PairingCandidate pair)throws IOException{
        if(!s(checkedMarker(vault,pair),"state").equals("pending"))throw new IOException("Enrollment is not pending");
    }
    private static void requireFresh(Vault vault,String peer)throws IOException{
        for(String category:List.of("replication","replication-outgoing","replication-ancestors","replication-conflicts","replication-retirements","replication-tombstones"))
            if(exists(safe(vault,vault.meta.resolve(category).resolve(peer))))throw new IOException("Existing peer state requires explicit maintenance");
        for(String category:List.of("replication-coordination","replication-capture","replication-enrollment"))
            if(exists(safe(vault,vault.meta.resolve(category).resolve(peer+".json"))))throw new IOException("Existing peer state requires explicit maintenance");
    }
    private record Saved(ReplicaIdentity.PairingCandidate pair,byte[] key,String marks){}
    private Saved load(String peer)throws IOException{
        Path file=credential(peer);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing or unsafe pair credential");
        requirePrivate(file,false);
        var row=bounded(file);
        if(!row.keySet().equals(Set.of("version","pair","root","key","marks_digest"))||!Long.valueOf(1).equals(row.get("version"))||
            !vault.root.toString().equals(s(row,"root"))||!ReplicaTransaction.hash(s(row,"marks_digest")))throw new IOException("Invalid credential scope");
        var pair=decodePair(row.get("pair"));scope(pair);if(!peer.equals(pair.peerReplica()))throw new IOException("Wrong peer credential");
        try{
            byte[] key=Base64.getDecoder().decode(s(row,"key"));if(key.length!=32)throw new IOException("Invalid credential size");
            return new Saved(pair,key,s(row,"marks_digest"));
        }catch(IllegalArgumentException ex){throw new IOException("Invalid credential encoding",ex);}
    }
    private void persist(Saved saved)throws IOException{
        Path target=credential(saved.pair().peerReplica());
        if(exists(target))throw new IOException("Pair credential already exists; recover explicitly");
        byte[] data=stringify(obj("version",1,"pair",saved.pair().json(),"root",vault.root.toString(),
            "key",Base64.getEncoder().encodeToString(saved.key()),"marks_digest",saved.marks())).getBytes(StandardCharsets.UTF_8);
        if(data.length>MAX_RECORD){Arrays.fill(data,(byte)0);throw new IOException("Credential record exceeds limit");}
        Path temp=Files.createTempFile(directory,".pair-",".tmp");
        try{
            restrict(temp,false);requirePrivate(temp,false);
            try(var out=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                var bytes=ByteBuffer.wrap(data);while(bytes.hasRemaining())out.write(bytes);out.force(true);
            }
            Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);
            requirePrivate(target,false);
        }finally{Arrays.fill(data,(byte)0);Files.deleteIfExists(temp);}
    }
    /** Publish approved credential first; no marker or checkpoint is inferred from a copied vault. */
    void prepare(ReplicaEnrollment.Result result)throws IOException{prepare(result,NONE);}
    void prepare(ReplicaEnrollment.Result result,Fault fault)throws IOException{
        synchronized(vault){
            var pair=result.pair();scope(pair);String peer=pair.peerReplica();
            requireFresh(vault,peer);
            if(ReplicaCoordinator.configured(vault,identity,stream).size()>=64)throw new IOException("Peer inventory capacity exhausted");
            if(!result.base().equals(RevisionManifest.capture(vault,identity,null)))throw new IOException("Approved base changed before credential preparation");
            byte[] key=result.key();
            try{persist(new Saved(pair,key,marksDigest(vault)));fault.after("credential");}
            finally{Arrays.fill(key,(byte)0);}
        }
    }
    /** Explicit retry after preparation or a crash. Never changes active Markdown. */
    ReplicaIdentity.PairingCandidate activate(String peer)throws IOException{return activate(peer,NONE);}
    ReplicaIdentity.PairingCandidate activate(String peer,Fault fault)throws IOException{
        synchronized(vault){
            var saved=load(peer);var pair=saved.pair();var key=saved.key();
            try{
                Path file=marker(vault,peer);var pending=markerBody(pair,key,saved.marks(),"pending");
                var active=markerBody(pair,key,saved.marks(),"active");
                if(exists(file)){
                    var prior=checkedMarker(vault,pair);
                    if(stringify(prior).equals(stringify(active))){
                        ReplicaCoordinator.open(vault,identity,pair);return pair;
                    }
                    if(!stringify(prior).equals(stringify(pending)))throw new IOException("Enrollment marker does not match credential");
                }
                var local=RevisionManifest.capture(vault,identity,null);
                if(!local.digest().equals(pair.commonBase())||!marksDigest(vault).equals(saved.marks()))
                    throw new IOException("Approved base or journal history changed; enrollment remains pending");
                if(!exists(file)){
                    requireFresh(vault,peer);
                    if(ReplicaCoordinator.configured(vault,identity,stream).size()>=64)throw new IOException("Peer inventory capacity exhausted");
                    write(file,pending);fault.after("marker");
                }
                var lane=ReplicaCoordinator.resumeEnrollment(vault,identity,pair,local,fault);
                ReplicaChangeCapture.resumeEnrollment(vault,identity,lane,peer,local);
                fault.after("capture");
                if(!local.equals(RevisionManifest.capture(vault,identity,null))||!marksDigest(vault).equals(saved.marks()))
                    throw new IOException("Local base changed during enrollment");
                write(file,active);fault.after("active");return pair;
            }finally{Arrays.fill(key,(byte)0);}
        }
    }
    /** The only credential accessor for future transport. No implicit activation or legacy adoption. */
    byte[] activeKey(ReplicaIdentity.PairingCandidate pair)throws IOException{
        synchronized(vault){
            scope(pair);var saved=load(pair.peerReplica());byte[] key=saved.key();
            try{
                if(!saved.pair().equals(pair)||!stringify(checkedMarker(vault,pair)).equals(stringify(markerBody(pair,key,saved.marks(),"active"))))
                    throw new IOException("Pair is not actively enrolled");
                ReplicaCoordinator.open(vault,identity,pair);
                return key.clone();
            }finally{Arrays.fill(key,(byte)0);}
        }
    }
}
