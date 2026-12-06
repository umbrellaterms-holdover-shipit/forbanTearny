package capabilities;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.Random;

/** Small living sketches of actual file regions. No full-file allocation or retained file handle. */
public final class FilePond {
    public static final long MAX_FILE_BYTES=256L*1024*1024;
    public static final int WINDOW_BYTES=FileCreature.MAX_NODES*4;
    public static final double WORLD=1000;
    private FilePond(){}
    public static double wrap(double v,double period){return v-period*Math.floor(v/period);}
    public static double delta(double from,double to,double period){return wrap(to-from+period/2,period)-period/2;}
    public static double distance(double ax,double ay,double bx,double by){return Math.hypot(delta(ax,bx,WORLD),delta(ay,by,WORLD));}
    public static final class Food {
        public final double x,y;
        private final byte[] material;
        public Food(double x,double y){this(x,y,new byte[]{0x43,0x6f,0x2d,0x58});}
        public Food(double x,double y,byte[] material){if(material.length==0||material.length>WINDOW_BYTES)throw new IllegalArgumentException("Invalid food");this.x=wrap(x,WORLD);this.y=wrap(y,WORLD);this.material=material.clone();}
        public byte[] material(){return material.clone();}
    }
    public record Genome(String name,Path source,long size,long start,byte[] bytes){
        public Genome {
            if(size<1||size>MAX_FILE_BYTES||start<0||start>=size||bytes.length!=Math.min(size,WINDOW_BYTES))
                throw new IllegalArgumentException("Invalid genome region");
            bytes=bytes.clone();
        }
        @Override public byte[] bytes(){return bytes.clone();}
        public long address(int local){return (start+local)%size;}
        public Genome flip(int local,int bit){
            byte[] copy=bytes.clone();FileCreature.flip(copy,local,bit);
            return new Genome(name+" ·",source,size,start,copy);
        }
        public Genome mutate(Random random,int expressed){
            byte[] copy=bytes.clone();
            int n=Math.max(1,Math.min(expressed,copy.length));
            // Mutate the expressed region, rather than a random unexpressed byte in a huge file.
            int count=1+random.nextInt(Math.min(4,n));
            for(int i=0;i<count;i++)FileCreature.flip(copy,random.nextInt(n),random.nextInt(8));
            if(java.util.Arrays.equals(copy,bytes))FileCreature.flip(copy,0,0);
            return new Genome(name+" ·",source,size,start,copy);
        }
        /** Raw-byte native Keflex ingestion: zero-pad, rotate right by read pointer, XOR.
         * A derived region is no longer represented as an unchanged source-file region. */
        public Genome ingest(byte[] other,int pointer){
            if(other.length<1||other.length>WINDOW_BYTES)throw new IllegalArgumentException("Invalid meal");
            int n=Math.max(bytes.length,other.length),shift=Math.floorMod(pointer,n);
            byte[] result=new byte[n];
            for(int i=0;i<bytes.length;i++)result[(i+shift)%n]=bytes[i];
            for(int i=0;i<other.length;i++)result[i]^=other[i];
            return new Genome(name.endsWith(" · fed")?name:name+" · fed",null,n,0,result);
        }
        public static Genome cross(Genome a,Genome b,Random random){
            int n=Math.max(a.bytes.length,b.bytes.length);
            byte[] result=new byte[n];
            for(int i=0;i<n;i++){
                int mask=random.nextInt(256),av=i<a.bytes.length?a.bytes[i]&255:0,bv=i<b.bytes.length?b.bytes[i]&255:0;
                result[i]=(byte)((av&mask)|(bv&~mask));
            }
            return new Genome("Hybrid",null,n,0,result);
        }
    }
    /** Uniform reservoir choice among eligible regular files in an explicitly selected folder. */
    public static Path randomFile(Path folder,Random random)throws IOException{
        Path chosen=null;long count=0;
        try(var entries=java.nio.file.Files.newDirectoryStream(folder)){
            for(Path path:entries){try{
                if(!java.nio.file.Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS))continue;
                long n=java.nio.file.Files.size(path);if(n<1||n>MAX_FILE_BYTES)continue;
                if(random.nextLong(++count)==0)chosen=path;
            }catch(IOException|SecurityException ignored){}}
        }
        if(chosen==null)throw new IOException("No nonempty files up to 256 MiB in selected folder");
        return chosen;
    }
    public static Genome read(Path path,long offset)throws IOException{
        try(RandomAccessFile file=new RandomAccessFile(path.toFile(),"r")){
            long size=file.length();
            if(size<1||size>MAX_FILE_BYTES)throw new IOException("File must contain 1 byte to 256 MiB");
            if(offset<0||offset>=size)throw new IOException("Start byte outside file");
            byte[] data=new byte[(int)Math.min(size,WINDOW_BYTES)];
            int first=(int)Math.min(data.length,size-offset);
            file.seek(offset);file.readFully(data,0,first);
            if(first<data.length){file.seek(0);file.readFully(data,first,data.length-first);}
            return new Genome(path.getFileName().toString(),path,size,offset,data);
        }
    }
    public static Genome sample(int variant){
        byte[] data=FileCreature.sample();
        // Four related but visibly distinct synthetic starter organisms.
        data[0]=(byte)(0x83|((variant%4)*0x10));
        for(int i=1;i<data.length;i+=4){
            data[i]=(byte)((data[i]&0xf0)|((data[i]+variant*3)%16));
            data[i+1]=(byte)((data[i+1]&0xf0)|((data[i+1]+variant*5)%16));
        }
        return new Genome("Pondling "+(variant+1),null,data.length,0,data);
    }
    public static final class Swimmer{
        public Genome genome;
        public FileCreature.Motion motion;
        public double scale;
        public double[] localX,localY,oldX,oldY;
        public double x,y,vx,vy,angle,spin,age;
        public int meals;
        public double nourishment,callGlow;
        public boolean held;
        public int biteTicks;
        public double nextBite,nextCall,nextWake;
        public float hue;
        public Swimmer(Genome genome,double x,double y,double angle){
            this.genome=genome;this.x=wrap(x,WORLD);this.y=wrap(y,WORLD);this.angle=angle;
            develop();nextBite=2+hue*5;nextCall=1+hue*7;nextWake=.15+hue*.8;
        }
        private void develop(){
            motion=new FileCreature.Motion(FileCreature.grow(genome.bytes,0,FileCreature.MAX_NODES));
            motion.alive=true;motion.pose();
            int n=motion.energy.length;localX=new double[n];localY=new double[n];oldX=new double[n];oldY=new double[n];
            double extent=1;
            for(int i=0;i<n;i++)extent=Math.max(extent,Math.hypot(motion.x[i],motion.y[i]));
            scale=Math.min(1.0,82/extent);
            hue=(float)(((genome.bytes[0]&255)*.61803398875+(genome.bytes[1%genome.bytes.length]&255)*.003)%1);
            geometry();System.arraycopy(localX,0,oldX,0,n);System.arraycopy(localY,0,oldY,0,n);
            motion.poke(0);
        }
        private void geometry(){
            double cx=0,cy=0;
            for(int i=0;i<localX.length;i++){cx+=motion.x[i];cy+=motion.y[i];}
            cx/=localX.length;cy/=localY.length;
            for(int i=0;i<localX.length;i++){localX[i]=(motion.x[i]-cx)*scale;localY[i]=(motion.y[i]-cy)*scale;}
        }
        public double px(int i){return x+Math.cos(angle)*localX[i]-Math.sin(angle)*localY[i];}
        public double py(int i){return y+Math.sin(angle)*localX[i]+Math.cos(angle)*localY[i];}
        public int hit(double mx,double my){
            int best=-1;double distance=17;
            for(int i=0;i<localX.length;i++){double d=distance(px(i),py(i),mx,my);if(d<distance){best=i;distance=d;}}
            return best;
        }
        public void ripple(double mx,double my,double strength){
            double dx=delta(mx,x,WORLD),dy=delta(my,y,WORLD),d=Math.hypot(dx,dy);
            if(d>165)return;
            double force=strength*(1-d/165);
            if(d<1){dx=Math.cos(angle);dy=Math.sin(angle);d=1;}
            vx+=force*dx/d;vy+=force*dy/d;spin+=force*.018*Math.sin(angle-Math.atan2(dy,dx));
            int near=0;double best=Double.MAX_VALUE;
            for(int i=0;i<localX.length;i++){double dd=distance(px(i),py(i),mx,my);if(dd<best){best=dd;near=i;}}
            motion.energy[near]=Math.max(motion.energy[near],Math.min(1,force*.65));
        }
        public void grab(){held=true;vx=vy=spin=0;}
        public void drag(double nx,double ny){x=wrap(nx,WORLD);y=wrap(ny,WORLD);}
        public void release(){held=false;}
        public void bite(){biteTicks=45;motion.poke(0);}
        public void eat(){meals++;nourishment=1;biteTicks=0;motion.poke(0);}
        public void ingest(byte[] material){genome=genome.ingest(material,motion.body.nextByte());develop();eat();nextBite=age+3+hue*4;}
        public boolean canEat(Swimmer prey){return prey!=this&&!prey.held&&distance(px(0),py(0),prey.px(0),prey.py(0))<20;}
        public void call(){callGlow=1;motion.poke(0);}
        public boolean reaches(Food food){return distance(px(0),py(0),food.x,food.y)<14;}
        public void step(double width,double height,double current){
            age+=1.0/60;if(biteTicks>0)biteTicks--;
            nourishment=Math.max(0,nourishment-.002);callGlow=Math.max(0,callGlow-.018);
            System.arraycopy(localX,0,oldX,0,localX.length);System.arraycopy(localY,0,oldY,0,localY.length);
            motion.step();geometry();
            double fx=0,fy=0,torque=0,weight=0,inertia=1;
            for(int i=1;i<localX.length;i++){
                var organ=motion.body.organs().get(i);int p=organ.parent();
                double dx=localX[i]-oldX[i],dy=localY[i]-oldY[i];
                double tx=localX[i]-localX[p],ty=localY[i]-localY[p],len=Math.max(.001,Math.hypot(tx,ty));
                double nx=-ty/len,ny=tx/len,normal=dx*nx+dy*ny,w=1+organ.thickness()*.12;
                double ax=-(dx*.10+normal*nx*.65)*w,ay=-(dy*.10+normal*ny*.65)*w;
                fx+=ax;fy+=ay;torque+=localX[i]*ay-localY[i]*ax;
                inertia+=w*(localX[i]*localX[i]+localY[i]*localY[i]);weight+=w;
            }
            if(held)return;
            double c=Math.cos(angle),s=Math.sin(angle);
            vx=vx*.965+(c*fx-s*fy)/Math.max(1,weight)*1.3;
            vy=vy*.965+(s*fx+c*fy)/Math.max(1,weight)*1.3;
            spin=spin*.94+torque/inertia*.65;
            // Periodic environmental current, continuous across the world seam.
            vx+=current*.028*Math.sin(y/WORLD*2*Math.PI+age*.2);
            vy+=current*.028*Math.cos(x/WORLD*2*Math.PI-age*.17);
            if(nourishment>0){vx+=nourishment*.008*Math.cos(angle);vy+=nourishment*.008*Math.sin(angle);}
            double speed=Math.hypot(vx,vy);if(speed>5){vx*=5/speed;vy*=5/speed;}
            spin=Math.max(-.09,Math.min(.09,spin));angle+=spin;x+=vx;y+=vy;
            x=wrap(x,WORLD);y=wrap(y,WORLD);
        }
    }
}
