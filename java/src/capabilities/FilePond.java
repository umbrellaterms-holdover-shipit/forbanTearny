package capabilities;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.Random;

/** Small living sketches of actual file regions. No full-file allocation or retained file handle. */
public final class FilePond {
    public static final long MAX_FILE_BYTES=256L*1024*1024;
    public static final int WINDOW_BYTES=FileCreature.MAX_NODES*4;
    private FilePond(){}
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
        public final Genome genome;
        public final FileCreature.Motion motion;
        public final double scale;
        public final double[] localX,localY,oldX,oldY;
        public double x,y,vx,vy,angle,spin,age;
        public final float hue;
        public Swimmer(Genome genome,double x,double y,double angle){
            this.genome=genome;this.x=x;this.y=y;this.angle=angle;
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
            for(int i=0;i<localX.length;i++){double d=Math.hypot(px(i)-mx,py(i)-my);if(d<distance){best=i;distance=d;}}
            return best;
        }
        public void ripple(double mx,double my,double strength){
            double dx=x-mx,dy=y-my,d=Math.hypot(dx,dy);
            if(d>165)return;
            double force=strength*(1-d/165);
            if(d<1){dx=Math.cos(angle);dy=Math.sin(angle);d=1;}
            vx+=force*dx/d;vy+=force*dy/d;spin+=force*.018*Math.sin(angle-Math.atan2(dy,dx));
            int near=0;double best=Double.MAX_VALUE;
            for(int i=0;i<localX.length;i++){double dd=Math.hypot(px(i)-mx,py(i)-my);if(dd<best){best=dd;near=i;}}
            motion.energy[near]=Math.max(motion.energy[near],Math.min(1,force*.65));
        }
        public void step(double width,double height,double current){
            age+=1.0/60;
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
            double c=Math.cos(angle),s=Math.sin(angle);
            vx=vx*.965+(c*fx-s*fy)/Math.max(1,weight)*1.3;
            vy=vy*.965+(s*fx+c*fy)/Math.max(1,weight)*1.3;
            spin=spin*.94+torque/inertia*.65;
            // A visible circulating current: environment, not file-derived propulsion.
            vx+=current*.028*Math.sin(y*.013+age*.2);
            vy+=current*.028*Math.cos(x*.012-age*.17);
            double speed=Math.hypot(vx,vy);if(speed>5){vx*=5/speed;vy*=5/speed;}
            spin=Math.max(-.09,Math.min(.09,spin));angle+=spin;x+=vx;y+=vy;
            double margin=20;
            if(x<margin){x=margin;vx=Math.abs(vx)*.65;}if(x>width-margin){x=Math.max(margin,width-margin);vx=-Math.abs(vx)*.65;}
            if(y<margin){y=margin;vy=Math.abs(vy)*.65;}if(y>height-margin){y=Math.max(margin,height-margin);vy=-Math.abs(vy)*.65;}
        }
    }
}
