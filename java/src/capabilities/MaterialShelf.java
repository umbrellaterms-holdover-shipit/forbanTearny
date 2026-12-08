package capabilities;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;

/** Explicit, non-consuming, one-slot local material shelf. Unlike IPC, this is
 * a retained value; publishing replaces the previous item, reading never does. */
public final class MaterialShelf {
    private MaterialShelf(){}
    public static final int MAX_BYTES=4*1024*1024;
    private static final int MAGIC=0x4d415431;
    public record Material(String name,String origin,byte[] bytes,int offset){
        public Material{
            if(name==null||name.isBlank()||name.length()>160||origin==null||origin.length()>160||
                bytes==null||bytes.length<1||bytes.length>MAX_BYTES||offset<0||offset>=bytes.length)
                throw new IllegalArgumentException("Invalid material");
            bytes=bytes.clone();
        }
        @Override public byte[] bytes(){return bytes.clone();}
        public String identity(){
            try{var sha=MessageDigest.getInstance("SHA-256");sha.update(ByteBuffer.allocate(4).putInt(offset).array());sha.update(bytes);return HexFormat.of().formatHex(sha.digest());}
            catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        }
    }
    public static Path path(){return Path.of(System.getProperty("user.home"),".forbantearny","material-shelf.bin");}
    public static void publish(Material m)throws IOException{publish(path(),m);}
    public static Material read()throws IOException{return read(path());}
    public static void publish(Path path,Material m)throws IOException{
        Path target=path.toAbsolutePath();Files.createDirectories(target.getParent());
        Path tmp=Files.createTempFile(target.getParent(),"material-",".tmp");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))){
                out.writeInt(MAGIC);out.writeUTF(m.name);out.writeUTF(m.origin);out.writeInt(m.offset);out.writeInt(m.bytes.length);out.write(m.bytes);out.writeUTF(m.identity());
            }
            try{Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    public static Material read(Path path)throws IOException{
        if(Files.size(path)>MAX_BYTES+2048L)throw new IOException("Oversized material");
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))){
            if(in.readInt()!=MAGIC)throw new IOException("Unknown material version");
            String name=in.readUTF(),origin=in.readUTF();int offset=in.readInt(),length=in.readInt();
            if(length<1||length>MAX_BYTES)throw new IOException("Invalid material size");
            byte[] bytes=in.readNBytes(length);if(bytes.length!=length)throw new EOFException();
            String id=in.readUTF();var m=new Material(name,origin,bytes,offset);
            if(!m.identity().equals(id)||in.read()!=-1)throw new IOException("Material integrity check failed");
            return m;
        }catch(IllegalArgumentException e){throw new IOException("Invalid material",e);}
    }
    public static String label(String name){String s=name==null||name.isBlank()?"Material":name.strip();return s.length()>160?s.substring(0,160):s;}
}
