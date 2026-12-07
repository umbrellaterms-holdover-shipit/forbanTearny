package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static chatterbox.Json.*;

/** Optional compact startup accelerator, never the authoritative index.
 * The generation ID and checksum bind it to a committed JSON generation.
 * Tokens are represented by UTF-16 offsets, not repeated JSON objects on disk.
 */
final class IndexWarmCache {
    private static final int MAGIC=0x43424931,MAX_TEXT_BYTES=128*1024*1024;
    record Loaded(Map<String,Map<String,Object>> docs){}
    private static void text(DataOutputStream out,String value)throws IOException{
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);
    }
    private static String text(DataInputStream in,int limit)throws IOException{
        int length=in.readInt();if(length<0||length>limit)throw new IOException("Invalid warm-index text length");
        byte[] bytes=in.readNBytes(length);if(bytes.length!=length)throw new EOFException();
        return new String(bytes,StandardCharsets.UTF_8);
    }
    static Loaded load(Path file,String generation,Map<String,Object> manifest)throws IOException{
        try(var raw=new BufferedInputStream(Files.newInputStream(file),65536);
            var checked=new CheckedInputStream(raw,new CRC32());var in=new DataInputStream(checked)){
            if(in.readInt()!=MAGIC||!in.readUTF().equals(generation)||in.readInt()!=manifest.size())throw new IOException("Stale warm index");
            var docs=new TreeMap<String,Map<String,Object>>();
            for(int i=0;i<manifest.size();i++){
                String path=text(in,65536),body=text(in,MAX_TEXT_BYTES);
                Object id=manifest.get(path);if(!(id instanceof String hash)||docs.containsKey(path)||!Vault.hash(path).equals(hash))throw new IOException("Invalid warm-index path");
                int count=in.readInt();if(count<0||count>body.length())throw new IOException("Invalid token count");
                var tokens=new ArrayList<Object>(count);int last=0;
                for(int pos=0;pos<count;pos++){
                    int start=in.readInt(),end=in.readInt();
                    if(start<last||end<=start||end>body.length())throw new IOException("Invalid token offsets");
                    tokens.add(obj("term",body.substring(start,end).toLowerCase(Locale.ROOT),"start",start,"end",end,"position",pos));last=end;
                }
                docs.put(path,obj("id",hash,"path",path,"text",body,"tokens",tokens));
            }
            long checksum=checked.getChecksum().getValue();
            if(in.readLong()!=checksum||in.read()!=-1)throw new IOException("Invalid warm-index checksum");
            return new Loaded(docs);
        }
    }
    static void save(Path file,String generation,Map<String,Map<String,Object>> docs)throws IOException{
        Files.createDirectories(file.getParent());Path temp=Files.createTempFile(file.getParent(),".warm-index-",".tmp");
        try{
            try(var raw=new BufferedOutputStream(Files.newOutputStream(temp),65536);
                var checked=new CheckedOutputStream(raw,new CRC32());var out=new DataOutputStream(checked)){
                out.writeInt(MAGIC);out.writeUTF(generation);out.writeInt(docs.size());
                for(var entry:docs.entrySet()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    String body=s(entry.getValue(),"text");text(out,entry.getKey());text(out,body);
                    var tokens=list(entry.getValue().get("tokens"));out.writeInt(tokens.size());
                    for(Object value:tokens){var token=map(value);out.writeInt(n(token,"start",-1));out.writeInt(n(token,"end",-1));}
                }
                out.writeLong(checked.getChecksum().getValue());
            }
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }
}
