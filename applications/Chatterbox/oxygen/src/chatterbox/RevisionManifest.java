package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static chatterbox.Json.*;

/** Versioned visible Markdown replication primitives. No network access or write authorization. */
final class RevisionManifest {
    static final int VERSION=1, MAX_CHUNK=256*1024, MAX_ENTRIES=100_000;
    private RevisionManifest(){}
    record Revision(String sha256,long bytes){
        Revision{if(sha256==null||!sha256.matches("[0-9a-f]{64}")||bytes<0)throw new IllegalArgumentException("Invalid revision");}
        Map<String,Object> json(){return obj("sha256",sha256,"bytes",bytes);}
    }
    static String pathId(String path){
        validatePath(path);return PortableHost.sha256(path);
    }
    private static void validatePath(String path){
        if(path==null||path.isEmpty()||path.length()>4096||path.indexOf('\\')>=0||path.indexOf(':')>=0||
           !StandardCharsets.UTF_8.newEncoder().canEncode(path)||!path.toLowerCase(Locale.ROOT).endsWith(".md"))
            throw new IllegalArgumentException("Invalid replication path");
        for(String part:path.split("/",-1)){
            if(part.isEmpty()||part.startsWith(".")||part.chars().anyMatch(c->c<32||c==127))
                throw new IllegalArgumentException("Protected replication path");
        }
        if(path.startsWith("Prompts/"))throw new IllegalArgumentException("Prompts excluded from knowledge scope");
    }
    /** Full means all visible non-prompt Markdown; partial absence is never evidence of deletion. */
    record Manifest(String vaultId,boolean full,SortedMap<String,Revision> entries){
        Manifest{
            if(!UUID.fromString(vaultId).toString().equals(vaultId))throw new IllegalArgumentException("Invalid vault ID");
            if(entries.size()>MAX_ENTRIES)throw new IllegalArgumentException("Manifest too large");
            var sorted=new TreeMap<String,Revision>();
            for(var e:entries.entrySet()){
                validatePath(e.getKey());sorted.put(e.getKey(),Objects.requireNonNull(e.getValue()));
            }
            entries=Collections.unmodifiableSortedMap(sorted);
        }
        Map<String,Object> json(){
            var rows=new ArrayList<Object>();
            entries.forEach((p,r)->rows.add(obj("path",p,"path_id",pathId(p),"revision",r.json())));
            return obj("version",VERSION,"vault_id",vaultId,"scope","visible-markdown","full",full,"entries",rows);
        }
        String digest(){return PortableHost.sha256(stringify(json()));}
        static Manifest parse(Map<String,Object> body){
            if(!body.keySet().equals(Set.of("version","vault_id","scope","full","entries"))||
                !integer(body.get("version"),VERSION)||!s(body,"scope").equals("visible-markdown")||
                !(body.get("full") instanceof Boolean))throw new IllegalArgumentException("Unsupported manifest");
            var rows=list(body.get("entries"));if(rows.size()>MAX_ENTRIES)throw new IllegalArgumentException("Manifest too large");
            var found=new TreeMap<String,Revision>();
            for(Object raw:rows){
                var row=map(raw);String path=s(row,"path");var rev=map(row.get("revision"));
                if(!row.keySet().equals(Set.of("path","path_id","revision"))||!pathId(path).equals(s(row,"path_id"))||
                   !rev.keySet().equals(Set.of("sha256","bytes")))throw new IllegalArgumentException("Invalid manifest entry");
                Object size=rev.get("bytes");
                if(!(size instanceof Long||size instanceof Integer))throw new IllegalArgumentException("Invalid revision size");
                if(found.putIfAbsent(path,new Revision(s(rev,"sha256"),((Number)size).longValue()))!=null)
                    throw new IllegalArgumentException("Duplicate path");
            }
            return new Manifest(s(body,"vault_id"),b(body,"full"),found);
        }
    }
    private static boolean integer(Object n,long expected){
        return (n instanceof Long||n instanceof Integer)&&((Number)n).longValue()==expected;
    }
    /** Fresh disk scan, never an index or timestamp-only revision. Caller holds physical writer lease. */
    static Manifest capture(Vault vault,ReplicaIdentity identity,Set<String> selected)throws IOException{
        synchronized(vault){
            var paths=new TreeSet<>(vault.freshNotes(false));
            if(selected!=null){
                for(String p:selected)validatePath(p);
                if(!paths.containsAll(selected))throw new IOException("Selected note not present");
                paths.retainAll(selected);
            }
            if(paths.size()>MAX_ENTRIES)throw new IOException("Manifest entry limit exceeded");
            var entries=new TreeMap<String,Revision>();
            for(String p:paths)entries.put(p,read(vault.path(p),0,0).revision());
            if(selected==null&&!paths.equals(new TreeSet<>(vault.freshNotes(false))))
                throw new IOException("Vault inventory changed during capture");
            // A second content pass rejects observed external changes during the scan.
            for(var e:entries.entrySet())if(!e.getValue().equals(read(vault.path(e.getKey()),0,0).revision()))
                throw new IOException("Vault contents changed during capture");
            if(selected==null&&!paths.equals(new TreeSet<>(vault.freshNotes(false))))
                throw new IOException("Vault inventory changed during verification");
            return new Manifest(identity.vaultId(),selected==null,entries);
        }
    }
    /** Checks actual independently captured full manifests, not matching strings supplied by a peer. */
    static String commonBase(ReplicaIdentity.PairingCandidate candidate,Manifest local,Manifest peer)throws IOException{
        if(!local.full()||!peer.full()||!candidate.vaultId().equals(local.vaultId())||
           !local.equals(peer)||!candidate.commonBase().equals(local.digest()))
            throw new IOException("Common base not verified");
        return local.digest(); // still not enrollment or authorization
    }
    record Change(String path,Revision before,Revision after){
        Change{validatePath(path);if(Objects.equals(before,after))throw new IllegalArgumentException("Empty change");}
        boolean tombstone(){return after==null;}
        Map<String,Object> json(){return obj("path",path,"path_id",pathId(path),"before",before==null?null:before.json(),
             "after",after==null?null:after.json(),"tombstone",tombstone());}
    }
    /** Read sets are explicit; this diff is not a reconstruction of atomic mutation history. */
    record Delta(String vaultId,String base,String target,List<Change> changes,SortedMap<String,Revision> readSet){
        Delta{
            changes=List.copyOf(changes);
            readSet=Collections.unmodifiableSortedMap(new TreeMap<>(readSet));
        }
        Map<String,Object> json(){
            var reads=new ArrayList<Object>();
            readSet.forEach((p,r)->reads.add(obj("path",p,"path_id",pathId(p),"revision",r==null?null:r.json())));
            return obj("version",VERSION,"vault_id",vaultId,"base",base,"target",target,
                "changes",changes.stream().map(Change::json).toList(),"read_set",reads);
        }
        String transactionId(){return PortableHost.sha256(stringify(json()));}
    }
    /** Only full snapshots can establish additions/deletions. Partial reads are intentionally not a write delta. */
    static Delta delta(Manifest base,Manifest target,Set<String> dependencies)throws IOException{
        if(!base.full()||!target.full()||!base.vaultId().equals(target.vaultId()))
            throw new IOException("Full same-vault coverage required for write delta");
        var paths=new TreeSet<>(base.entries().keySet());paths.addAll(target.entries().keySet());
        var changes=new ArrayList<Change>();var reads=new TreeMap<String,Revision>();
        for(String path:paths){
            var before=base.entries().get(path);var after=target.entries().get(path);
            if(!Objects.equals(before,after)){changes.add(new Change(path,before,after));reads.put(path,before);}
        }
        for(String path:dependencies){validatePath(path);reads.put(path,base.entries().get(path));}
        return new Delta(base.vaultId(),base.digest(),target.digest(),changes,reads);
    }
    record Chunk(long offset,byte[] data,String sha256){
        Chunk{data=data.clone();if(offset<0||data.length>MAX_CHUNK||!PortableHost.sha256(data).equals(sha256))
            throw new IllegalArgumentException("Invalid chunk");}
        @Override public byte[] data(){return data.clone();}
    }
    private record Read(Revision revision,byte[] data){}
    /** At most one chunk plus a fixed buffer in memory. Rehash the entire file on each read to reject stale revisions. */
    static Chunk chunk(Vault vault,Manifest manifest,String path,long offset,int length)throws IOException{
        validatePath(path);Revision expected=manifest.entries().get(path);
        if(expected==null||offset<0||length<=0||length>MAX_CHUNK||offset>expected.bytes())
            throw new IOException("Invalid blob range");
        var result=read(vault.path(path),offset,(int)Math.min(length,expected.bytes()-offset));
        if(!expected.equals(result.revision()))throw new IOException("Blob revision changed");
        return new Chunk(offset,result.data(),PortableHost.sha256(result.data()));
    }
    private static Read read(Path file,long offset,int length)throws IOException{
        var before=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!before.isRegularFile())throw new IOException("Expected regular knowledge file");
        MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
        byte[] buffer=new byte[8192],data=new byte[length];long pos=0;
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            for(int n;(n=in.read(buffer))!=-1;){
                digest.update(buffer,0,n);
                long start=Math.max(pos,offset),end=Math.min(pos+n,offset+length);
                if(start<end)System.arraycopy(buffer,(int)(start-pos),data,(int)(start-offset),(int)(end-start));
                pos+=n;
            }
        }
        var after=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!after.isRegularFile()||before.size()!=pos||after.size()!=pos||
            !before.lastModifiedTime().equals(after.lastModifiedTime())||
            !Objects.equals(before.fileKey(),after.fileKey())||offset>pos||length>pos-offset)
            throw new IOException("File changed during revision read");
        StringBuilder hex=new StringBuilder(64);for(byte b:digest.digest()){int v=b&255;hex.append("0123456789abcdef".charAt(v>>>4)).append("0123456789abcdef".charAt(v&15));}
        return new Read(new Revision(hex.toString(),pos),data);
    }
}
