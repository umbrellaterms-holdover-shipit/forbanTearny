package capabilities;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Explicit local collection, with immutable material and real parent references. */
public final class AtlasCabinet {
    public static final int MAX_ITEMS=128, MAX_BYTES=4*1024*1024, MAX_TOTAL=16*1024*1024;
    private static final int MAGIC=0x41544331;
    public record Specimen(String id,String name,byte[] bytes,int offset,List<String> parents,String recipe){
        public Specimen{
            if(id==null||id.length()>64||name==null||name.isBlank()||name.length()>160||bytes==null||bytes.length<1||bytes.length>MAX_BYTES||
                offset<0||offset>=bytes.length||parents==null||parents.size()>2||recipe==null||recipe.length()>160)throw new IllegalArgumentException("Invalid specimen");
            bytes=bytes.clone();parents=List.copyOf(parents);
        }
        @Override public byte[] bytes(){return bytes.clone();}
        public int size(){return bytes.length;}
    }
    private final LinkedHashMap<String,Specimen> items=new LinkedHashMap<>();
    private int total;
    public List<Specimen> all(){return List.copyOf(items.values());}
    public Specimen get(String id){return items.get(id);}
    public int total(){return total;}
    private void insert(Specimen s){
        if(items.size()>=MAX_ITEMS||total+s.size()>MAX_TOTAL)throw new IllegalStateException("Cabinet capacity");
        for(String parent:s.parents())if(!items.containsKey(parent))throw new IllegalArgumentException("Missing parent");
        if(items.putIfAbsent(s.id(),s)!=null)throw new IllegalArgumentException("Duplicate specimen");
        total+=s.size();
    }
    public Specimen keep(String name,byte[] bytes,int offset,List<String> parents,String recipe){
        var s=new Specimen(UUID.randomUUID().toString(),name,bytes,offset,parents,recipe);insert(s);return s;
    }
    /** Roll back an unsuccessful save, or explicitly remove a leaf. */
    public boolean remove(String id){
        if(items.values().stream().anyMatch(s->s.parents().contains(id)))return false;
        var s=items.remove(id);if(s==null)return false;total-=s.size();return true;
    }
    public void save(Path file)throws IOException{
        Path p=file.toAbsolutePath();Files.createDirectories(p.getParent());Path temp=Files.createTempFile(p.getParent(),"cabinet-",".tmp");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))){
                out.writeInt(MAGIC);out.writeInt(items.size());
                for(var s:items.values()){
                    out.writeUTF(s.id());out.writeUTF(s.name());out.writeUTF(s.recipe());out.writeInt(s.offset());out.writeInt(s.parents().size());
                    for(String parent:s.parents())out.writeUTF(parent);
                    out.writeInt(s.size());out.write(s.bytes);
                }
            }
            try{Files.move(temp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,p,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
    public static AtlasCabinet load(Path file)throws IOException{
        var c=new AtlasCabinet();if(!Files.exists(file))return c;
        if(Files.size(file)>MAX_TOTAL+MAX_ITEMS*2048L)throw new IOException("Cabinet too large");
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))){
            if(in.readInt()!=MAGIC)throw new IOException("Invalid cabinet version");
            int count=in.readInt();if(count<0||count>MAX_ITEMS)throw new IOException("Invalid specimen count");
            for(int i=0;i<count;i++){
                String id=in.readUTF(),name=in.readUTF(),recipe=in.readUTF();int at=in.readInt(),n=in.readInt();
                if(n<0||n>2)throw new IOException("Invalid parents");
                List<String> parents=new ArrayList<>();for(int j=0;j<n;j++)parents.add(in.readUTF());
                int len=in.readInt();if(len<1||len>MAX_BYTES||c.total+len>MAX_TOTAL)throw new IOException("Invalid material length");
                byte[] bytes=in.readNBytes(len);if(bytes.length!=len)throw new EOFException();
                c.insert(new Specimen(id,name,bytes,at,parents,recipe));
            }
            if(in.read()!=-1)throw new IOException("Unexpected trailing data");
        }catch(IllegalArgumentException|IllegalStateException e){throw new IOException("Invalid cabinet",e);}
        return c;
    }
}
