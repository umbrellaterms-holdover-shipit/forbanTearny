package chatterbox;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.*;
import static chatterbox.Json.*;

/** Persistent byte-verified cache. One scope directory per physical vault or trusted remote stream. */
final class VoiceCache {
    static final long DEFAULT_QUOTA=256L*1024*1024;
    private static final int MAX_HEADER=4096,MAX_ENTRIES=4096;
    private static final Object DISK=new Object();
    private final Path root;
    private final long quota;
    private final Map<String,CompletableFuture<byte[]>> flights=new HashMap<>();
    interface Fetch{byte[] load()throws Exception;}
    record Stats(long bytes,int entries,int pinned,long quota){}
    VoiceCache(Path root,long quota){
        this.root=root.toAbsolutePath().normalize();
        if(quota<0||quota>32L*1024*1024*1024)throw new IllegalArgumentException("Invalid cache quota");
        this.quota=quota;
    }
    private interface DiskTask<T>{T run()throws IOException;}
    private <T>T disk(DiskTask<T> task)throws IOException{
        synchronized(DISK){
            Files.createDirectories(root);
            if(Files.isSymbolicLink(root))throw new IOException("Linked voice cache directory");
            try(var channel=FileChannel.open(root.resolve(".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
                var lock=channel.lock()){
                try(var paths=Files.newDirectoryStream(root,".stage-*")){for(Path p:paths)Files.deleteIfExists(p);}
                return task.run();
            }
        }
    }
    private Path file(VoiceArtifact a){return root.resolve(a.id()+".voice");}
    private Path pin(Path p){return p.resolveSibling(p.getFileName()+".pin");}
    private void drop(Path p)throws IOException{Files.deleteIfExists(p);Files.deleteIfExists(pin(p));}
    private List<Path> entries()throws IOException{
        try(var files=Files.list(root)){
            return files.filter(p->p.getFileName().toString().matches("[0-9a-f]{64}\\.voice"))
                .filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).toList();
        }
    }
    private byte[] read(VoiceArtifact a)throws IOException{
        Path p=file(a);if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))return null;
        try{
            if(Files.size(p)>MAX_HEADER+4L+VoiceArtifact.MAX_BYTES)throw new IOException("Oversized cached artifact");
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)))){
                int n=in.readInt();if(n<1||n>MAX_HEADER)throw new IOException("Invalid cached header");
                byte[] header=in.readNBytes(n);if(header.length!=n)throw new IOException("Truncated cached header");
                var saved=VoiceArtifact.from(map(parse(new String(header,java.nio.charset.StandardCharsets.UTF_8))));
                if(!saved.equals(a))throw new IOException("Cached manifest mismatch");
                byte[] bytes=in.readNBytes(a.bytes()+1);a.verify(bytes);
                Files.setLastModifiedTime(p,FileTime.fromMillis(System.currentTimeMillis()));
                return bytes;
            }
        }catch(IOException|RuntimeException corrupt){drop(p);return null;}
    }
    byte[] get(VoiceArtifact a)throws IOException{return disk(()->read(a));}
    /** Find a verified local rendition without consulting a synthesizer or remote manifest. */
    private VoiceArtifact header(Path p)throws IOException{
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)))){
            int n=in.readInt();if(n<1||n>MAX_HEADER)throw new IOException("Invalid cached header");
            byte[] header=in.readNBytes(n);if(header.length!=n)throw new IOException("Truncated cached header");
            var artifact=VoiceArtifact.from(map(parse(new String(header,java.nio.charset.StandardCharsets.UTF_8))));
            if(!p.equals(file(artifact)))throw new IOException("Cached artifact filename mismatch");
            return artifact;
        }
    }
    /** Metadata-only bounded scan. The selected artifact is verified again at playback. */
    List<VoiceArtifact> manifests()throws IOException{
        return disk(()->{
            var paths=new ArrayList<>(entries());var times=new HashMap<Path,Long>();
            for(Path p:paths)times.put(p,Files.getLastModifiedTime(p,LinkOption.NOFOLLOW_LINKS).toMillis());
            paths.sort(Comparator.<Path>comparingLong(times::get).reversed().thenComparing(Path::toString));
            var result=new ArrayList<VoiceArtifact>();
            for(Path p:paths){if(result.size()>=MAX_ENTRIES)break;
                try{result.add(header(p));}catch(IOException|RuntimeException corrupt){drop(p);}
            }return List.copyOf(result);
        });
    }
    VoiceArtifact find(String textHash,String profile,String recipe)throws IOException{
        if(!textHash.matches("[0-9a-f]{64}")||!profile.isEmpty()&&!profile.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid cache lookup");
        for(var artifact:manifests())if(artifact.textHash().equals(textHash)&&(profile.isEmpty()||artifact.profile().equals(profile))&&
            artifact.recipe().equals(recipe)&&get(artifact)!=null)return artifact;
        return null;
    }

    private boolean room(long needed)throws IOException{
        var paths=new ArrayList<>(entries());long used=0;int count=paths.size();
        for(Path p:paths)used+=Files.size(p);
        if(needed>quota)return false;
        // Don't evict unpinned material if pinned material alone makes admission impossible.
        long pinned=0;int pins=0;for(Path p:paths)if(Files.exists(pin(p),LinkOption.NOFOLLOW_LINKS)){pinned+=Files.size(p);pins++;}
        if(pinned+needed>quota||pins>=MAX_ENTRIES)return false;
        var times=new HashMap<Path,Long>();for(Path p:paths)times.put(p,Files.getLastModifiedTime(p,LinkOption.NOFOLLOW_LINKS).toMillis());
        paths.sort(Comparator.<Path>comparingLong(times::get).thenComparing(Path::toString));
        for(Path p:paths){
            if(used+needed<=quota&&count<MAX_ENTRIES)break;
            if(Files.exists(pin(p),LinkOption.NOFOLLOW_LINKS))continue;
            used-=Files.size(p);count--;drop(p);
        }
        return used+needed<=quota&&count<MAX_ENTRIES;
    }
    boolean put(VoiceArtifact a,byte[] bytes)throws IOException{
        a.verify(bytes);
        return disk(()->{
            if(read(a)!=null)return true;
            byte[] header=stringify(a.json()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(header.length>MAX_HEADER||!room(4L+header.length+bytes.length))return false;
            Path stage=Files.createTempFile(root,".stage-",".tmp");
            try{
                try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(stage)))){
                    out.writeInt(header.length);out.write(header);out.write(bytes);
                }
                try(var channel=FileChannel.open(stage,StandardOpenOption.WRITE)){channel.force(true);}
                Files.move(stage,file(a),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                return true;
            }finally{Files.deleteIfExists(stage);}
        });
    }
    /** At most one fetch per artifact per cache instance; never calls fetch in cache-only mode. */
    byte[] acquire(VoiceArtifact a,boolean allowFetch,Fetch fetch)throws Exception{
        byte[] hit=get(a);if(hit!=null)return hit;
        if(!allowFetch)throw new IOException("Voice not cached; fetching disabled");
        CompletableFuture<byte[]> future;boolean leader;
        synchronized(flights){
            future=flights.get(a.id());leader=future==null;
            if(leader){future=new CompletableFuture<>();flights.put(a.id(),future);}
        }
        if(!leader){
            try{return future.get().clone();}catch(ExecutionException ex){if(ex.getCause() instanceof Exception e)throw e;throw new IOException("Voice fetch failed",ex.getCause());}
        }
        try{
            byte[] bytes=get(a);
            if(bytes==null){bytes=Objects.requireNonNull(fetch.load());a.verify(bytes);put(a,bytes);}
            future.complete(bytes.clone());return bytes;
        }catch(Exception|Error failure){future.completeExceptionally(failure);throw failure;}
        finally{synchronized(flights){flights.remove(a.id(),future);}}
    }
    /** Exact remote resource binding to a previously verified artifact. Kept inside this
     * already scoped cache. A missing or corrupt binding never selects another rendition. */
    private Path bindingFile(String key){
        if(!key.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid voice binding key");
        return root.resolve(key+".voice-ref");
    }
    byte[] getBound(String key)throws IOException{return getBound(key,null);}
    byte[] getBound(String key,String textHash)throws IOException{
        return disk(()->{
            Path p=bindingFile(key);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))return null;
            try{
                if(Files.size(p)>MAX_HEADER)throw new IOException("Oversized voice binding");
                var row=Json.read(p);
                if(!row.keySet().equals(Set.of("version","key","artifact"))||n(row,"version",0)!=1||!key.equals(s(row,"key")))
                    throw new IOException("Invalid voice binding");
                var artifact=VoiceArtifact.from(map(row.get("artifact")));
                if(textHash!=null&&!artifact.textHash().equals(textHash))return null;
                byte[] bytes=read(artifact);
                if(bytes==null)Files.deleteIfExists(p);
                return bytes;
            }catch(IOException|RuntimeException bad){Files.deleteIfExists(p);return null;}
        });
    }
    /** Exact alias metadata hint; caller must verify actual bytes before playback. */
    VoiceArtifact boundManifest(String key,String textHash)throws IOException{
        return disk(()->{
            Path p=bindingFile(key);
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))return null;
            try{
                if(Files.size(p)>MAX_HEADER)return null;
                var row=Json.read(p);
                if(!row.keySet().equals(Set.of("version","key","artifact"))||n(row,"version",0)!=1||!key.equals(s(row,"key")))return null;
                var a=VoiceArtifact.from(map(row.get("artifact")));
                if(!a.textHash().equals(textHash)||!Files.isRegularFile(file(a),LinkOption.NOFOLLOW_LINKS))return null;
                return a.equals(header(file(a)))?a:null;
            }catch(IOException|RuntimeException corrupt){return null;}
        });
    }
    boolean rememberBinding(String key,VoiceArtifact artifact)throws IOException{
        return disk(()->{
            if(read(artifact)==null)return false;
            Path p=bindingFile(key);
            if(Files.isSymbolicLink(p))throw new IOException("Linked voice binding");
            // Bound auxiliary metadata independently. Evict oldest aliases only, never voice data.
            var refs=new ArrayList<Path>();
            try(var files=Files.newDirectoryStream(root,"*.voice-ref")){
                for(Path f:files)if(Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS))refs.add(f);
            }
            if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS)&&refs.size()>=MAX_ENTRIES){
                var times=new HashMap<Path,Long>();
                for(Path f:refs)times.put(f,Files.getLastModifiedTime(f,LinkOption.NOFOLLOW_LINKS).toMillis());
                refs.sort(Comparator.<Path>comparingLong(times::get).thenComparing(Path::toString));
                for(int i=0;i<=refs.size()-MAX_ENTRIES;i++)Files.deleteIfExists(refs.get(i));
            }
            write(p,obj("version",1,"key",key,"artifact",artifact.json()));return true;
        });
    }
    boolean pin(VoiceArtifact a,boolean pinned)throws IOException{
        return disk(()->{
            if(read(a)==null)return false;
            if(pinned)Files.write(pin(file(a)),new byte[0],StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,LinkOption.NOFOLLOW_LINKS);
            else Files.deleteIfExists(pin(file(a)));
            return true;
        });
    }
    void clear(boolean includePinned)throws IOException{
        disk(()->{for(Path p:entries())if(includePinned||!Files.exists(pin(p),LinkOption.NOFOLLOW_LINKS))drop(p);return null;});
    }
    Stats stats()throws IOException{
        return disk(()->{long bytes=0;int count=0,pinned=0;for(Path p:entries()){bytes+=Files.size(p);count++;if(Files.exists(pin(p),LinkOption.NOFOLLOW_LINKS))pinned++;}return new Stats(bytes,count,pinned,quota);});
    }
}
