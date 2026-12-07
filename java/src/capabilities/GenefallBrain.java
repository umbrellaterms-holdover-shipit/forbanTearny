package capabilities;

import capabilities.Genefall.V;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Body development plus the local Ganglion dense kernel, branching graph choice
 * and baseline/candidate parameter mutation adapted to whole-episode reward.
 * Source: Ganglion main 5ce9add6534c4c9ba625afb64d9fa860e3d2438d. */
public final class GenefallBrain {
    private GenefallBrain(){}
    public record Bone(int parent,V center,V half,V axis,double density){}
    public record Muscle(int a,int b,V anchorA,V anchorB,double rest,double strength){}
    public record Body(List<Bone> bones,List<Muscle> muscles,double radius){}
    static final V[] DIR={new V(1,0,0),new V(-1,0,0),new V(0,1,0),new V(0,-1,0),new V(0,0,1),new V(0,0,-1)};
    static final class Draw {
        final byte[] bytes;final FileCreature.Bits bits;
        Draw(byte[] bytes,int offset){this.bytes=bytes;bits=new FileCreature.Bits(bytes,Math.floorMod(offset,bytes.length));}
        int pick(int n){return (int)(bits.next(16)%n);}
        double unit(){return bits.next(16)/65536.0;}
    }
    public static Body grow(byte[] bytes){
        Draw r=new Draw(bytes,3);int n=5+r.pick(8);
        ArrayList<Bone> bones=new ArrayList<>();ArrayList<Muscle> muscles=new ArrayList<>();
        Set<V> occupied=new HashSet<>();V zero=new V(0,0,0);occupied.add(zero);
        bones.add(new Bone(-1,zero,new V(.38,.25,.39),DIR[4],350+r.unit()*450));
        double radius=1;
        for(int i=1;i<n;i++){
            int parent=r.pick(i),direction=r.pick(DIR.length);V center=null,dir=null;
            // Deterministic bounded fallback prevents coincident bones even for constant streams.
            for(int a=0;a<i&&center==null;a++){
                int p=(parent+a)%i;
                for(int b=0;b<DIR.length;b++){
                    V d=DIR[(direction+b)%DIR.length],c=bones.get(p).center.add(d);
                    if(!occupied.contains(c)){parent=p;center=c;dir=d;break;}
                }
            }
            if(center==null)break;
            occupied.add(center);double thick=.13+r.unit()*.14,len=.30+r.unit()*.16;
            V half=new V(thick+Math.abs(dir.x())*(len-thick),thick+Math.abs(dir.y())*(len-thick),thick+Math.abs(dir.z())*(len-thick));
            V hingeAxis=DIR[r.pick(DIR.length)];if(Math.abs(hingeAxis.dot(dir))>.5)hingeAxis=Math.abs(dir.y())>.5?DIR[0]:DIR[2];
            bones.add(new Bone(parent,center,half,hingeAxis,350+r.unit()*450));radius=Math.max(radius,center.length()+.7);
            V side=hingeAxis.cross(dir).unit();double lever=.18+r.unit()*.13;
            for(int sign:new int[]{-1,1}){
                V aa=dir.mul(.18).add(side.mul(lever*sign)),ab=dir.mul(-.18).add(side.mul(lever*sign));
                double rest=center.add(ab).sub(bones.get(parent).center.add(aa)).length();
                muscles.add(new Muscle(parent,i,aa,ab,rest,70+r.unit()*260));
            }
        }
        return new Body(List.copyOf(bones),List.copyOf(muscles),radius);
    }
    public record Region(int parent,int extra,int width,int inputs,int start,String activation){}
    public static final class Policy {
        public final int sensors,muscles;public final List<Region> regions;public final float[] weights;
        public final float[][] activity;public float[] previous;
        public Policy(byte[] bytes,int sensors,int muscles){
            if(sensors<1||muscles<1||sensors>256||muscles>64)throw new IllegalArgumentException("channel count");
            this.sensors=sensors;this.muscles=muscles;
            Draw r=new Draw(bytes,23);int count=3+r.pick(5);ArrayList<Region> out=new ArrayList<>();int start=0;
            // Ganglion RandomGraph: parent drawn from earlier regions or most recent,
            // widths and nonlinearities are genetic; output integrates all regions.
            for(int i=0;i<count;i++){
                int parent=i==0?-1:r.pick(100)<50?r.pick(i):i-1;
                int extra=i>1&&r.pick(100)<45?r.pick(i):-1;
                if(extra==parent)extra=-1;
                int width=new int[]{4,8,16,32}[r.pick(4)];
                int in=(parent<0?sensors+muscles:out.get(parent).width)+(extra<0?0:out.get(extra).width);
                out.add(new Region(parent,extra,width,in,start,new String[]{"tanh","sin","relu","sigmoid"}[r.pick(4)]));start+=(in+1)*width;
            }
            int total=sensors+muscles;for(Region node:out)total+=node.width;
            out.add(new Region(-2,-1,muscles,total,start,"sigmoid"));start+=(total+1)*muscles;
            regions=List.copyOf(out);weights=new float[start];activity=new float[out.size()][];previous=new float[muscles];
            Draw w=new Draw(bytes,53);
            for(Region node:regions){double limit=Math.sqrt(6.0/(node.inputs+node.width));
                for(int i=0;i<node.inputs*node.width;i++)weights[node.start+i]=(float)((2*w.unit()-1)*limit);}
        }
        static float[] join(float[] a,float[] b){float[] out=Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,out,a.length,b.length);return out;}
        static float[] dense(float[] input,int channels,int units,float[] weights){
        int rows=1,taps=1,kernelSize=channels*units,width=units,features=channels;float[] out=new float[rows*width],w=weights;
        for(int row=0;row<rows;row++){
            int dest=row*width;
            for(int tap=0;tap<taps;tap++){
                int source=taps==1?row:row+tap-1;if(source<0||source>=rows)continue;
                int src=source*features,base=tap*features*width;
                for(int channel=0;channel<features;channel++){
                    float value=input[src+channel];int kernel=base+channel*width;
                    for(int j=0;j<width;j++)out[dest+j]+=value*w[kernel+j];
                }
            }
            for(int j=0;j<width;j++)out[dest+j]+=w[kernelSize+j];
        }

            return out;
        }
        public float[] act(float[] input){
            if(input.length!=sensors)throw new IllegalArgumentException("sensor width");
            float[] root=join(input,previous),all=root;
            for(int i=0;i<regions.size();i++){
                Region n=regions.get(i);float[] in=n.parent==-2?all:n.parent<0?root:activity[n.parent];
                if(n.extra>=0)in=join(in,activity[n.extra]);
                float[] w=Arrays.copyOfRange(weights,n.start,n.start+(n.inputs+1)*n.width);
                float[] value=dense(in,n.inputs,n.width,w);
                for(int j=0;j<value.length;j++){double v=value[j];value[j]=(float)switch(n.activation){case "sin"->Math.sin(v);case "relu"->Math.max(0,Math.min(4,v));case "sigmoid"->1/(1+Math.exp(-Math.max(-20,Math.min(20,v))));default->Math.tanh(v);};if(!Float.isFinite(value[j]))throw new IllegalStateException("Nonfinite brain");}
                activity[i]=value;if(i<regions.size()-1)all=join(all,value);
            }
            previous=activity[regions.size()-1].clone();return previous.clone();
        }
        public void reset(){Arrays.fill(previous,0);Arrays.fill(activity,null);}
    }
    public static final class Search {
        public final Policy policy;public float[] champion;public double best=Double.NEGATIVE_INFINITY,last=Double.NaN;
        public long trials,accepted;public boolean candidate;
        final Draw mutation;int sweep;
        public Search(byte[] bytes,Policy policy){this.policy=policy;champion=policy.weights.clone();mutation=new Draw(bytes,89);}
        public void finish(double score){
            last=score;trials++;
            if(Double.isFinite(score)&&score>best+1e-6){best=score;champion=policy.weights.clone();if(candidate)accepted++;}
            System.arraycopy(champion,0,policy.weights,0,champion.length);policy.reset();
        }
        public void next(){
            System.arraycopy(champion,0,policy.weights,0,champion.length);policy.reset();candidate=true;
            int count=Math.min(64,champion.length);
            int start=Math.floorMod(sweep++*37+mutation.pick(champion.length),champion.length-count+1);
            double rate=.06+.13*mutation.unit();
            for(int i=0;i<count;i++){double d=(mutation.unit()*2-1)*rate;
                // A constant stream must still permit exploration rather than mutate zero forever.
                if(Math.abs(d)<1e-5)d=(i%2==0?1:-1)*rate*.5;
                policy.weights[start+i]=(float)Math.max(-8,Math.min(8,policy.weights[start+i]+d));}
        }
        public void replay(){System.arraycopy(champion,0,policy.weights,0,champion.length);policy.reset();candidate=false;}
    }
    public record Saved(byte[] genome,float[] weights){}
    public static void save(Path p,byte[] bytes,float[] weights)throws IOException{
        if(bytes.length<1||bytes.length>4096||weights.length>100000)throw new IOException("Champion size");
        Path dir=p.toAbsolutePath().getParent();Files.createDirectories(dir);Path tmp=Files.createTempFile(dir,"genefall-",".tmp");
        try{try(var out=new DataOutputStream(Files.newOutputStream(tmp))){out.writeInt(0x47464c32);out.writeInt(bytes.length);out.write(bytes);out.writeInt(weights.length);for(float w:weights){if(!Float.isFinite(w))throw new IOException("Nonfinite weight");out.writeFloat(w);}}
            try{Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,p,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    public static Saved load(Path p)throws IOException{
        if(Files.size(p)>500000)throw new IOException("Champion too large");
        try(var in=new DataInputStream(Files.newInputStream(p))){if(in.readInt()!=0x47464c32)throw new IOException("Champion version");
            int n=in.readInt();if(n<1||n>4096)throw new IOException("Genome size");byte[] bytes=in.readNBytes(n);if(bytes.length!=n)throw new EOFException();
            int m=in.readInt();if(m<1||m>100000)throw new IOException("Weight count");float[] w=new float[m];for(int i=0;i<m;i++){w[i]=in.readFloat();if(!Float.isFinite(w[i]))throw new IOException("Nonfinite weight");}
            if(in.read()!=-1)throw new IOException("Trailing champion data");return new Saved(bytes,w);}
    }
}
