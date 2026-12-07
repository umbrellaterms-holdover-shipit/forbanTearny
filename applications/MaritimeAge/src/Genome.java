import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Natural genomes reference original files; only generated genomes own local bytes. */
final class Genome {
    final Path path;
    final long size;
    final String hash;
    final boolean natural,missing;
    final long modified;
    final Traits traits;
    final Texture06.Profile texture;
    record Traits(int color,double smooth,double plane,double reflect,double rough,double spread,double branch,double vertical) {}
    Genome(Path path,long size,String hash)throws IOException{
        this(path,size,hash,false,false,0);
    }
    Genome(Path path,long size,String hash,boolean natural,boolean missing,long modified)throws IOException{
        this.path=path;this.size=size;this.hash=hash;this.natural=natural;this.missing=missing;this.modified=modified;
        traits=missing?new Traits(0x59666b,0,0,0,1,0,0,0):express();texture=missing?Texture06.NONE:Texture06.express(hash);
    }
    String identity(){return natural?"source:"+path.toString():"generated:"+hash;}
    void requireReadable()throws IOException{
        if(missing)throw new IOException("Source material no longer exists: "+path);
        if(natural&&(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!path.toRealPath().equals(path)||
            Files.size(path)!=size||Files.getLastModifiedTime(path,LinkOption.NOFOLLOW_LINKS).toMillis()!=modified))
            throw new IOException("Source changed; reopen this world: "+path);
    }
    static Path store()throws IOException{return Files.createDirectories(Build03.DATA.resolve("genomes"));}
    static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    static Genome publish(Path tmp)throws IOException{
        try{
            var md=digest();long size=Files.size(tmp);
            try(var in=new DigestInputStream(new BufferedInputStream(Files.newInputStream(tmp)),md)){
                in.transferTo(OutputStream.nullOutputStream());
            }
            String hash=HexFormat.of().formatHex(md.digest());
            Path dst=store().resolve(hash);
            if(!Files.exists(dst))Build03.atomic(tmp,dst);
            else if(Files.size(dst)!=size)throw new IOException("Genome cache size mismatch: "+hash);
            return new Genome(dst,size,hash);
        }finally{Files.deleteIfExists(tmp);}
    }
    static Genome importFile(Path source)throws IOException{
        Path p=source.toRealPath();
        long size=Files.size(p),modified=Files.getLastModifiedTime(p).toMillis();
        Survey06.validateEntry(p,size,Build03.ROOT,Build03.EXCLUDED);
        if(!Survey06.available(p,size,Build03.ROOT,Build03.EXCLUDED))throw new IOException("Unavailable source");
        var md=digest();
        try(var in=new DigestInputStream(new BufferedInputStream(Files.newInputStream(p)),md)){
            byte[] buffer=new byte[65536];while(in.read(buffer)!=-1){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();}
        }
        var result=new Genome(p,size,HexFormat.of().formatHex(md.digest()),true,false,modified);
        result.requireReadable();return result;
    }
    static Genome restoreSource(Path path,String priorHash)throws IOException{
        Survey06.validateEntry(path,0,Build03.ROOT,Build03.EXCLUDED);
        try{
            var attrs=Files.readAttributes(path,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!attrs.isRegularFile()||!path.toRealPath().equals(path))return new Genome(path,0,priorHash,true,true,0);
            return importFile(path);
        }catch(NoSuchFileException absent){
            System.err.println("Source matter deleted: "+path);
            return new Genome(path,0,priorHash,true,true,0);
        }
    }
    static Genome bytes(byte[] bytes)throws IOException{
        Path tmp=Files.createTempFile(store(),"incoming-",".tmp");
        try{Files.write(tmp,bytes);return publish(tmp);}finally{Files.deleteIfExists(tmp);}
    }
    static Genome open(String hash,long size)throws IOException{
        if(!hash.matches("[0-9a-f]{64}")||size<0)throw new IOException("Invalid genome reference");
        Path path=store().resolve(hash);
        if(Files.size(path)!=size)throw new IOException("Missing or changed genome: "+hash);
        return new Genome(path,size,hash);
    }
    /** Buffered random byte access; bounded memory, including multi-GB genomes. */
    static final class Reader implements AutoCloseable {
        final RandomAccessFile file;final long size;
        final byte[] block=new byte[65536];long base=-1;int count;
        Reader(Genome g)throws IOException{g.requireReadable();file=new RandomAccessFile(g.path.toFile(),"r");size=g.size;}
        int at(long p)throws IOException{
            if(p<0||p>=size)return 0;
            if(base<0||p<base||p-base>=count){
                base=p/block.length*block.length;file.seek(base);
                count=(int)Math.min(block.length,size-base);file.readFully(block,0,count);
            }
            return block[(int)(p-base)]&255;
        }
        public void close()throws IOException{file.close();}
    }
    static Genome cross(Genome a,Genome b,Genome soil,long offset)throws IOException{
        Path tmp=Files.createTempFile(store(),"child-",".tmp");long length=Math.max(a.size,b.size),last=0;
        try{
            try(var ar=new Reader(a);var br=new Reader(b);var sr=new Reader(soil);
                var out=new BufferedOutputStream(Files.newOutputStream(tmp))){
                long p=soil.size==0?0:Math.floorMod(offset,soil.size);
                for(long i=0;i<length;i++){
                    int mask=sr.at(p),v=(ar.at(i)&mask)|(br.at(i)&~mask);
                    if(v!=0)last=i+1;out.write(v);
                    if(soil.size>0&&++p==soil.size)p=0;
                }
            }
            try(var f=new RandomAccessFile(tmp.toFile(),"rw")){f.setLength(last);}
            return publish(tmp);
        }finally{Files.deleteIfExists(tmp);}
    }
    static Genome ingest(Genome a,Genome b,long rotation)throws IOException{
        Path tmp=Files.createTempFile(store(),"ingest-",".tmp");long n=Math.max(a.size,b.size);
        try{
            try(var ar=new Reader(a);var br=new Reader(b);var out=new BufferedOutputStream(Files.newOutputStream(tmp))){
                long r=n==0?0:Math.floorMod(rotation,n);
                for(long i=0;i<n;i++)out.write(ar.at(i>=r?i-r:n-(r-i))^br.at(i));
            }
            return publish(tmp);
        }finally{Files.deleteIfExists(tmp);}
    }
    /** Sample contiguous windows distributed over the whole genome, not just its prefix. */
    byte[] sample(int n)throws IOException{
        requireReadable();if(size==0)return new byte[0];int length=(int)Math.min(size,n);byte[] out=new byte[length];
        int windows=(length+1023)/1024;
        try(var f=new RandomAccessFile(path.toFile(),"r")){
            for(int w=0;w<windows;w++){
                int start=w*1024,k=Math.min(1024,length-start);
                long p=size<=n?start:(long)((size-k)*(w/(double)Math.max(1,windows-1)));
                f.seek(p);f.readFully(out,start,k);
            }
        }
        return out;
    }
    static double clamp(double x){return Math.max(0,Math.min(1,x));}
    Traits express()throws IOException{
        byte[] a=sample(65536);if(a.length==0)return new Traits(0xdce9f1,Surface06.trait(hash,0),Surface06.trait(hash,4),.9,.1,.25,.2,.5);
        double[] sum=new double[3];int[] count=new int[3];double mean=0,sq=0,transition=0,bit=0,repeat=0;
        for(int i=0;i<a.length;i++){
            int v=a[i]&255;sum[i%3]+=v;count[i%3]++;mean+=v;sq+=v*v;bit+=Integer.bitCount(v)/8.0;
            if(i>0){int p=a[i-1]&255;transition+=Math.abs(v-p)/255.0;if(v==p)repeat++;}
        }
        mean/=a.length;double variance=clamp(Math.sqrt(Math.max(0,sq/a.length-mean*mean))/128);
        double t=transition/Math.max(1,a.length-1),r=repeat/Math.max(1,a.length-1),b=bit/a.length;
        int color=0;for(int i=0;i<3;i++){int c=(int)(36+219*clamp((sum[i]/Math.max(1,count[i]))/255));color=(color<<8)|c;}
        // Independent, continuous, deterministic expressions; deliberately experimental.
        return new Traits(color,Surface06.trait(hash,0),Surface06.trait(hash,4),
            clamp(.08+.9*b),clamp(.08+.9*t),clamp(.2+.8*variance),clamp(.15+.85*t),clamp(.15+.7*r));
    }
    byte[] sound()throws IOException{return sound(2000);}
    byte[] sound(int millis)throws IOException{
        if(millis<100||millis>2000)throw new IllegalArgumentException("Sound duration 100..2000 ms");
        int n=22050*millis/1000;byte[] a=sample(n);byte[] pcm=new byte[n*2];
        if(a.length==0){return pcm;}
        double mean=0;for(byte b:a)mean+=b&255;mean/=a.length;
        double peak=0;for(byte b:a)peak=Math.max(peak,Math.abs((b&255)-mean));
        for(int i=0;i<n;i++){
            // Raw signed waveform. Constant genomes get a byte/length-dependent pulse.
            double signal=peak>0?((a[i%a.length]&255)-mean)/peak:
                Math.sin(2*Math.PI*i*(40+mean*4+Math.log1p(size)*11)/22050.0);
            double envelope=Math.min(1,i/Math.min(220.0,n*.1))*Math.min(1,(n-1-i)/Math.min(1800.0,n*.18));
            int v=(int)(signal*envelope*8500);
            pcm[i*2]=(byte)v;pcm[i*2+1]=(byte)(v>>8);
        }
        return pcm;
    }
    /** Port of Keflex's circular, low-endian bit consumption. No rejection loops. */
    static final class Keflex implements AutoCloseable {
        Genome genome;Reader reader;long ptr,buffer;int bits;
        record State(long ptr,long buffer,int bits){}
        Keflex(Genome g,long offset)throws IOException{genome=g;reader=new Reader(g);ptr=g.size==0?0:Math.floorMod(offset,g.size);}
        long bits(int k)throws IOException{
            if(k<1||k>53)throw new IllegalArgumentException("Keflex bits 1..53");
            while(bits<k){buffer|=(long)reader.at(ptr)<<bits;bits+=8;if(genome.size>0&&++ptr==genome.size)ptr=0;}
            long result=buffer&((1L<<k)-1);buffer>>>=k;bits-=k;return result;
        }
        double random()throws IOException{return bits(53)*0x1.0p-53;}
        int choose(int n)throws IOException{if(n<=0)throw new IllegalArgumentException("empty choices");return (int)(bits(53)%n);}
        State state(){return new State(ptr,buffer,bits);}
        void restore(State s){if(s.ptr<0||s.ptr>=Math.max(1,genome.size)||s.bits<0||s.bits>7)throw new IllegalArgumentException("state");ptr=s.ptr;buffer=s.buffer;bits=s.bits;}
        void ingest(Genome other)throws IOException{Genome next=Genome.ingest(genome,other,ptr);reader.close();genome=next;reader=new Reader(next);}
        public void close()throws IOException{reader.close();}
    }
}
