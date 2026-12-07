package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.*;
import static chatterbox.Json.*;

/** Machine-local bounded remote catalog, never an authoritative knowledge replica.
 * Scope is supplied by the trusted selection/handshake, not discovered from disk. */
final class OfflineListenCatalog {
    static final int MAX_BYTES=8*1024*1024, MAX_ROWS=ListenCatalog.LIMIT;
    private static final int MAGIC=0x4f4c4301;
    record Snapshot(List<Map<String,Object>> rows,int total,boolean truncated){
        Snapshot{rows=List.copyOf(rows);}
    }
    private final Path file;
    private final String scope;
    OfflineListenCatalog(Path root,String scope){
        if(scope==null||!scope.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid catalog scope");
        this.scope=scope;file=root.toAbsolutePath().normalize().resolve(scope).resolve("listen-catalog-v1.bin");
    }
    static String bindingKey(Map<String,Object> row)throws IOException{
        try{
            var meta=map(row.get("speech"));String id=s(meta,"id"),revision=s(meta,"revision"),key=s(meta,"cache_key");
            if(!b(meta,"ready")||!UUID.fromString(id).toString().equals(id)||!id.equals(s(row,"id"))||!revision.equals(s(row,"revision"))||
                !revision.matches("[0-9a-f]{64}")||!key.matches("[0-9a-f]{64}")||s(row,"question").isBlank())
                throw new IOException("Invalid cached voice source");
            return PortableHost.sha256(stringify(arr("remote-voice-binding-v1",id,revision,key,PortableHost.sha256(s(row,"question")))));
        }catch(IllegalArgumentException ex){throw new IOException("Invalid cached voice source",ex);}
    }
    private static Map<String,Object> checked(Map<String,Object> row)throws IOException{
        String id=s(row,"id"),question=s(row,"question"),note=s(row,"note"),revision=s(row,"revision");
        try{
            if(!UUID.fromString(id).toString().equals(id)||question.isBlank()||question.length()>8192||note.length()>2048||
                !b(row,"enabled")||!revision.matches("[0-9a-f]{64}"))throw new IOException("Invalid cached catalog row");
            var meta=map(row.get("speech"));
            if(!id.equals(s(meta,"id"))||!revision.equals(s(meta,"revision"))||!(meta.get("ready") instanceof Boolean))
                throw new IOException("Invalid cached speech identity");
            boolean ready=b(meta,"ready");String key=s(meta,"cache_key");int bytes=n(meta,"bytes",0);
            if(ready&&(!key.matches("[0-9a-f]{64}")||bytes<44||bytes>VoiceArtifact.MAX_BYTES))
                throw new IOException("Invalid cached speech metadata");
            return Map.copyOf(obj("id",id,"question",question,"note",note,"enabled",true,"revision",revision,
                "speech",Map.copyOf(obj("id",id,"revision",revision,"ready",ready,"cache_key",ready?key:"","bytes",ready?bytes:0))));
        }catch(IllegalArgumentException ex){throw new IOException("Invalid cached catalog row",ex);}
    }
    private static Snapshot validate(List<Map<String,Object>> rows,int total)throws IOException{
        if(rows.size()>MAX_ROWS||total<rows.size())throw new IOException("Invalid catalog bounds");
        var result=new ArrayList<Map<String,Object>>();var ids=new HashSet<String>();long chars=0;
        for(var raw:rows){
            var row=checked(raw);chars+=s(row,"question").length()+s(row,"note").length();
            if(chars>ListenCatalog.MAX_TEXT_CHARS||!ids.add(s(row,"id")))throw new IOException("Catalog text limit or duplicate identity");
            result.add(row);
        }
        return new Snapshot(result,total,result.size()<total);
    }
    // Fixed schema avoids recursive parsing of corrupt local JSON.
    private static void put(DataOutputStream out,String text)throws IOException{
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);
    }
    private static String get(DataInputStream in,int max)throws IOException{
        int size=in.readInt();if(size<0||size>max)throw new IOException("Invalid catalog string size");
        byte[] bytes=in.readNBytes(size);if(bytes.length!=size)throw new EOFException();
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }
    void save(List<Map<String,Object>> rows,int total)throws IOException{
        var snapshot=validate(rows,total);var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buffer)){
            out.writeInt(MAGIC);put(out,scope);out.writeInt(total);out.writeInt(snapshot.rows().size());
            for(var row:snapshot.rows()){
                var meta=map(row.get("speech"));
                for(String k:List.of("id","question","note","revision"))put(out,s(row,k));
                out.writeBoolean(b(meta,"ready"));put(out,s(meta,"cache_key"));out.writeInt(n(meta,"bytes",0));
                if(buffer.size()>MAX_BYTES-64)throw new IOException("Catalog byte limit exceeded");
            }
        }
        byte[] payload=buffer.toByteArray();
        Files.createDirectories(file.getParent());
        if(Files.isSymbolicLink(file.getParent())||Files.isSymbolicLink(file))throw new IOException("Linked catalog path");
        Path stage=Files.createTempFile(file.getParent(),".listen-",".tmp");
        try{
            try(var out=Files.newOutputStream(stage)){out.write(payload);out.write(PortableHost.sha256(payload).getBytes(StandardCharsets.US_ASCII));}
            try(var channel=FileChannel.open(stage,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(stage,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(stage);}
    }
    Optional<Snapshot> load()throws IOException{
        if(Files.isSymbolicLink(file.getParent())||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return Optional.empty();
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] all=stream.readNBytes(MAX_BYTES+1);
            if(all.length<64||all.length>MAX_BYTES)throw new IOException("Catalog size invalid");
            byte[] payload=Arrays.copyOf(all,all.length-64);
            if(!PortableHost.sha256(payload).equals(new String(all,all.length-64,64,StandardCharsets.US_ASCII)))
                throw new IOException("Catalog checksum mismatch");
            try(var in=new DataInputStream(new ByteArrayInputStream(payload))){
                if(in.readInt()!=MAGIC||!scope.equals(get(in,64)))throw new IOException("Catalog scope/version mismatch");
                int total=in.readInt(),size=in.readInt();
                if(size<0||size>MAX_ROWS||total<size)throw new IOException("Catalog bounds invalid");
                var rows=new ArrayList<Map<String,Object>>();
                for(int i=0;i<size;i++){
                    String id=get(in,36),question=get(in,32768),note=get(in,8192),revision=get(in,64);
                    boolean ready=in.readBoolean();String key=get(in,64);int bytes=in.readInt();
                    rows.add(obj("id",id,"question",question,"note",note,"enabled",true,"revision",revision,
                        "speech",obj("id",id,"revision",revision,"ready",ready,"cache_key",key,"bytes",bytes)));
                }
                if(in.read()!=-1)throw new IOException("Unexpected catalog trailing data");
                return Optional.of(validate(rows,total));
            }
        }catch(IOException|RuntimeException corrupt){return Optional.empty();}
    }
    /** Cache-only exact binding. Missing bytes never trigger a metadata request. */
    static byte[] cached(VoiceCache cache,Map<String,Object> row)throws IOException{
        byte[] bytes=cache.getBound(bindingKey(row),PortableHost.sha256(s(row,"question")));
        if(bytes==null)throw new IOException("Exact voice is not cached");
        return bytes;
    }
    /** Metadata hints only: actual playback re-verifies bytes. No cache scan by text. */
    static ListenCatalog.Snapshot project(Snapshot snapshot,VoiceCache cache)throws IOException{
        var rows=new ArrayList<ListenCatalog.Row>();
        for(var row:snapshot.rows()){
            VoiceArtifact a=null;
            if(b(map(row.get("speech")),"ready"))
                a=cache.boundManifest(bindingKey(row),PortableHost.sha256(s(row,"question")));
            rows.add(new ListenCatalog.Row(row,a));
        }
        return new ListenCatalog.Snapshot(rows,snapshot.total(),snapshot.truncated());
    }
}
