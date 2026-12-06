package capabilities;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class NativeFileChannel {
    private final Path path;private final int slots,blockSize;
    public NativeFileChannel(Path root,String name,int slots,int blockSize)throws IOException{
        if(!name.matches("[A-Za-z0-9_-]+")||name.toUpperCase(Locale.ROOT).matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")||slots<1||blockSize<1)throw new IllegalArgumentException("Invalid channel");
        this.path=root.resolve(name);this.slots=slots;this.blockSize=blockSize;Files.createDirectories(path.resolve("saved"));
    }
    private Path slot(int i){return path.resolve(String.format(Locale.ROOT,"slot_%04d",i));}
    public void write(byte[] data)throws IOException{
        if(data.length>blockSize)throw new IllegalArgumentException("Block exceeds capacity");
        for(int i=0;i<slots;i++){
            Path s=slot(i);try{Files.createDirectory(s);}catch(FileAlreadyExistsException e){continue;}
            Path temp=s.resolve("writing");
            try{Files.write(temp,data,StandardOpenOption.CREATE_NEW);}
            catch(IOException e){Files.deleteIfExists(temp);Files.deleteIfExists(s);throw e;}
            Files.move(temp,s.resolve("ready"),StandardCopyOption.ATOMIC_MOVE);return;
        }throw new IOException("FileChannel full");
    }
    public Block read()throws IOException{
        record Candidate(Path slot,long time){}
        List<Candidate> list=new ArrayList<>();
        for(int i=0;i<slots;i++){Path s=slot(i);try{list.add(new Candidate(s,Files.getLastModifiedTime(s.resolve("ready")).to(java.util.concurrent.TimeUnit.NANOSECONDS)));}catch(NoSuchFileException ignored){}}
        list.sort(Comparator.comparingLong(Candidate::time).thenComparing(c->c.slot().toString()));
        for(Candidate c:list){
            Path reading=c.slot().resolve("reading");
            try{Files.move(c.slot().resolve("ready"),reading,StandardCopyOption.ATOMIC_MOVE);}
            catch(NoSuchFileException|FileAlreadyExistsException e){continue;}
            return new Block(c.slot(),Files.readAllBytes(reading));
        }throw new IOException("FileChannel empty");
    }
    public final class Block{
        private final Path slot;private final byte[] data;private boolean finished;
        private Block(Path slot,byte[] data){this.slot=slot;this.data=data;}
        public byte[] data(){return data;}
        public void ack()throws IOException{
            if(finished)throw new IllegalStateException("Block already released");
            Files.delete(slot.resolve("reading"));finished=true;Files.delete(slot);
        }
        public Path save()throws IOException{
            if(finished)throw new IllegalStateException("Block already released");
            Path destination=path.resolve("saved").resolve(UUID.randomUUID().toString().replace("-","")+".bin");
            Files.move(slot.resolve("reading"),destination,StandardCopyOption.ATOMIC_MOVE);finished=true;Files.delete(slot);return destination;
        }
    }
    public Map<String,Integer> inspect()throws IOException{
        Map<String,Integer> states=new LinkedHashMap<>();for(String k:List.of("empty","writing","ready","reading","unknown"))states.put(k,0);
        for(int i=0;i<slots;i++){
            String state="unknown";
            try(var children=Files.list(slot(i))){
                List<String> names=children.map(p->p.getFileName().toString()).toList();
                if(names.size()==1&&List.of("writing","ready","reading").contains(names.get(0)))state=names.get(0);
            }catch(NoSuchFileException e){state="empty";}
            states.merge(state,1,Integer::sum);
        }return states;
    }
    public static Map<String,Object> roundtrip(String text)throws IOException{
        byte[] payload=text.getBytes(StandardCharsets.UTF_8);if(payload.length>4096)throw new IllegalArgumentException("Message exceeds 4096 UTF-8 bytes");
        Path root=Files.createTempDirectory("forban-ipc-");
        try{
            NativeFileChannel ch=new NativeFileChannel(root,"toy",2,4096);
            var before=ch.inspect();ch.write(payload);var published=ch.inspect();Block block=ch.read();var claimed=ch.inspect();
            String received=new String(block.data(),StandardCharsets.UTF_8);block.ack();
            return Map.of("before",before,"published",published,"claimed",claimed,"after",ch.inspect(),"received",received,"bytes",payload.length);
        }finally{
            try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
    }
}
