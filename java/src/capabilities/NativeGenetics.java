package capabilities;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class NativeGenetics {
    private final Map<String,byte[]> strands=new LinkedHashMap<>();
    private final Map<String,String> names=new HashMap<>();
    private byte[] child,mask;
    private final Set<Long> changed=new HashSet<>();
    private long aBits;
    public NativeGenetics(){sample();}
    public void sample(){
        strands.put("a",NativeKeflex.SAMPLE);
        strands.put("b","Grow roots, follow rivers.\n".repeat(8).getBytes(StandardCharsets.UTF_8));
        byte[] soil=new byte[256];byte[] pattern={(byte)0xaa,0x55,(byte)0xf0,0x0f};
        for(int i=0;i<soil.length;i++)soil[i]=pattern[i%4];strands.put("mask",soil);
        for(String role:strands.keySet())names.put(role,"sample "+role);clear();
    }
    private void clear(){child=null;mask=null;changed.clear();aBits=0;}
    public void load(String role,Path path)throws IOException{
        if(!strands.containsKey(role))throw new IllegalArgumentException("Invalid parent");
        byte[] bytes=NativeKeflex.readGenome(path);clear();strands.put(role,bytes);names.put(role,path.getFileName().toString());
    }
    public void breed(String mode,int seed,int share){
        if(!mode.equals("file")&&!mode.equals("random"))throw new IllegalArgumentException("Invalid mask mode");
        if(share<0||share>100)throw new IllegalArgumentException("Invalid share");
        byte[] a=strands.get("a"),b=strands.get("b"),soil=strands.get("mask");
        int n=Math.max(Math.max(a.length,b.length),mode.equals("file")?soil.length:0);
        clear();byte[] next=new byte[n],applied=new byte[n];long bits=0;
        SplittableRandom rng=new SplittableRandom(seed);
        for(int i=0;i<n;i++){
            int m;
            if(mode.equals("file"))m=NativeKeflex.at(soil,i);
            else if(share==0||share==100)m=share==100?255:0;
            else{m=0;for(int j=0;j<8;j++)if(rng.nextInt(100)<share)m|=1<<j;}
            applied[i]=(byte)m;next[i]=(byte)GenomeMaskBlend.combine(NativeKeflex.at(a,i),NativeKeflex.at(b,i),m);bits+=Integer.bitCount(m);
        }
        child=next;mask=applied;aBits=bits;
    }
    public void mutate(int count,int seed){
        if(child==null)throw new IllegalStateException("Breed an offspring first");
        long total=8L*child.length;
        if(count<1||count>Math.min(65536,total))throw new IllegalArgumentException("Invalid mutation count");
        SplittableRandom rng=new SplittableRandom(seed);Set<Long> positions=new HashSet<>();
        // Floyd sampling: exactly count distinct positions, even for tiny genomes.
        for(long j=total-count;j<total;j++){long t=rng.nextLong(j+1);if(!positions.add(t))positions.add(j);}
        for(long bit:positions){FileCreature.flip(child,(int)(bit/8),(int)(bit%8));if(!changed.add(bit))changed.remove(bit);}
    }
    public void resetMutations() {
        if (child == null) throw new IllegalStateException("Breed an offspring first");
        for (long bit : changed) {
            FileCreature.flip(child,(int)(bit/8),(int)(bit%8));
        }
        changed.clear();
    }
    public String save(Path path)throws IOException{
        if(child==null)throw new IllegalStateException("Breed an offspring first");
        if(!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bin"))throw new IOException("Choose a new .bin file");
        Files.write(path,child,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);return path.toString();
    }
    private static Map<String,Object> summary(byte[] a,int length,String name,int offset){
        List<Integer> preview=new ArrayList<>();
        for(int i=offset;i<Math.min(length,offset+64);i++)preview.add(NativeKeflex.at(a,i));
        return Map.of("name",name,"bytes",length,"preview",preview);
    }
    public Map<String,Object> info(int offset){
        Map<String,Object> out=new HashMap<>();
        for(var e:strands.entrySet())out.put(e.getKey(),summary(e.getValue(),e.getValue().length,names.get(e.getKey()),offset));
        out.put("offset",offset);
        if(child!=null){int n=child.length;out.put("child",summary(child,n,"offspring",offset));out.put("used_mask",summary(mask,n,"applied mask",offset));
            out.put("parents",List.of(summary(strands.get("a"),n,"padded a",offset),summary(strands.get("b"),n,"padded b",offset)));
            out.put("a_bits",aBits);out.put("total_bits",8L*n);out.put("changed_bits",changed.size());}
        return out;
    }
}
