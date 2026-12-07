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
        Draw r=new Draw(Genefall.expression(bytes,13),0);
        // Whole-genome developmental loci: odd position weights ensure even a
        // distant single-bit change can affect the bone budget, not just color.
        int boneLocus=0,branchLocus=0;
        for(int i=0;i<bytes.length;i++){
            int bits=Integer.bitCount(bytes[i]&255);
            boneLocus+=bits*(1+2*(i%8));
            branchLocus+=bits*(1+i%5);
        }
        int n=3+Math.floorMod(boneLocus+r.pick(16),16),style=Math.floorMod(branchLocus+r.pick(5),5);
        ArrayList<Bone> bones=new ArrayList<>();ArrayList<Muscle> muscles=new ArrayList<>();
        V zero=new V(0,0,0),rootHalf=new V(.24+r.unit()*.65,.18+r.unit()*.53,.24+r.unit()*.65);
        bones.add(new Bone(-1,zero,rootHalf,DIR[4],280+r.unit()*620));
        double radius=rootHalf.length();
        for(int i=1;i<n;i++){
            int chosen=r.pick(i),direction=r.pick(DIR.length);V center=null,dir=null,half=null;int parent=-1;
            double thick=.10+r.unit()*.22,len=.24+r.unit()*.64,gap=.08+r.unit()*.22;
            int preferred=switch(style){case 0->i-1;case 1->0;case 2->i/2;case 3->r.pick(2)==0?0:chosen;default->chosen;};
            for(int a=0;a<i&&center==null;a++){
                int p=(preferred+a)%i;Bone base=bones.get(p);
                for(int k=0;k<DIR.length;k++){
                    V d=DIR[(direction+k)%DIR.length];
                    V h=new V(thick+Math.abs(d.x())*(len-thick),thick+Math.abs(d.y())*(len-thick),thick+Math.abs(d.z())*(len-thick));
                    double reach=Math.abs(d.x())*(base.half.x()+h.x())+Math.abs(d.y())*(base.half.y()+h.y())+Math.abs(d.z())*(base.half.z()+h.z())+gap;
                    V point=base.center.add(d.mul(reach));boolean clear=true;
                    for(Bone old:bones){V delta=point.sub(old.center);if(Math.abs(delta.x())<h.x()+old.half.x()+.02&&Math.abs(delta.y())<h.y()+old.half.y()+.02&&Math.abs(delta.z())<h.z()+old.half.z()+.02){clear=false;break;}}
                    if(clear){parent=p;center=point;dir=d;half=h;break;}
                }
            }
            if(center==null)break;
            V axis=DIR[r.pick(DIR.length)];if(Math.abs(axis.dot(dir))>.5)axis=Math.abs(dir.y())>.5?DIR[0]:DIR[2];
            bones.add(new Bone(parent,center,half,axis,280+r.unit()*620));radius=Math.max(radius,center.length()+half.length());
            Bone base=bones.get(parent);V side=axis.cross(dir).unit();int count=1+r.pick(3);if(i==1)count=Math.max(2,count);
            double reach=center.sub(base.center).length();
            for(int k=0;k<count;k++){
                int sign=k%2==0?1:-1;double lever=.12+r.unit()*.27;
                V aa=dir.mul(reach*.22).add(side.mul(sign*lever)),ab=dir.mul(-reach*.22).add(side.mul(sign*lever));
                if(k==2){aa=aa.add(axis.mul(.12));ab=ab.sub(axis.mul(.12));}
                double rest=center.add(ab).sub(base.center.add(aa)).length();
                muscles.add(new Muscle(parent,i,aa,ab,rest,60+r.unit()*350));
            }
        }
        return new Body(List.copyOf(bones),List.copyOf(muscles),radius);
    }
    /** Keflex mutation, deterministic by parent and attempt number. Try several
     * distinct loci rather than repeatedly mutating an unchanged expressed body. */
    public static byte[] bodyMutation(byte[] parent,long attempt){
        Body before=grow(parent);var bits=new FileCreature.Bits(Genefall.expression(parent,73),Math.floorMod(attempt,64));
        for(int i=0;i<32;i++){
            byte[] child=parent.clone();int pos=(int)Math.floorMod(attempt*37+i*19+bits.next(16),child.length);
            child[pos]^=(byte)(1<<((bits.next(3)+i)%8));
            if(!grow(child).equals(before))return child;
        }
        return null;
    }
    public record Spec(int parent,int extra,int width,String activation,int taps){public Spec(int parent,int extra,int width,String activation){this(parent,extra,width,activation,1);}}
    public record Region(int parent,int extra,int width,int inputs,int start,String activation,int taps){public int parameters(){return (inputs*taps+1)*width;}}
    public static final class Policy {
        public final int sensors,muscles;public final List<Region> regions;public final float[] weights;
        public final float[][] activity;public final float[] previous;
        private final float[][] values;
        private final float[][] history;
        private final float[] root,all,scratch;
        public static List<Spec> genetic(byte[] bytes){
            Draw r=new Draw(bytes,23);int count=3+r.pick(5);ArrayList<Spec> out=new ArrayList<>();
            for(int i=0;i<count;i++){
                int parent=i==0?-1:r.pick(100)<50?r.pick(i):i-1;
                int extra=i>1&&r.pick(100)<45?r.pick(i):-1;if(extra==parent)extra=-1;
                int width=new int[]{4,8,16,32}[r.pick(4)];
                out.add(new Spec(parent,extra,width,new String[]{"tanh","sin","relu","sigmoid"}[r.pick(4)]));
            }return List.copyOf(out);
        }
        public List<Spec> specs(){
            return regions.subList(0,regions.size()-1).stream().map(n->new Spec(n.parent,n.extra,n.width,n.activation,n.taps)).toList();
        }
        public Policy(byte[] bytes,int sensors,int muscles){this(bytes,sensors,muscles,genetic(bytes));}
        public Policy(byte[] bytes,int sensors,int muscles,List<Spec> graph){
            if(sensors<1||muscles<1||sensors>256||muscles>64||graph.isEmpty()||graph.size()>24)throw new IllegalArgumentException("Graph size");
            this.sensors=sensors;this.muscles=muscles;ArrayList<Region> out=new ArrayList<>();int start=0;
            for(int i=0;i<graph.size();i++){
                Spec s=graph.get(i);
                if(s.parent< -1||s.parent>=i||s.extra< -1||s.extra>=i||s.extra>=0&&s.extra==s.parent||s.width<1||s.width>64||s.taps!=1&&s.taps!=3||!Set.of("tanh","sin","relu","sigmoid","linear").contains(s.activation))throw new IllegalArgumentException("Invalid region "+(i+1));
                int in=(s.parent<0?sensors+muscles:out.get(s.parent).width)+(s.extra<0?0:out.get(s.extra).width);
                out.add(new Region(s.parent,s.extra,s.width,in,start,s.activation,s.taps));start+=(in*s.taps+1)*s.width;
            }
            int total=sensors+muscles;for(Region node:out)total+=node.width;
            out.add(new Region(-2,-1,muscles,total,start,"sigmoid",1));start+=(total+1)*muscles;
            if(start>100000)throw new IllegalArgumentException("Graph exceeds weight budget");
            regions=List.copyOf(out);weights=new float[start];activity=new float[out.size()][];previous=new float[muscles];
            values=new float[out.size()][];history=new float[out.size()][];int largest=0;for(int i=0;i<out.size();i++){Region node=out.get(i);values[i]=new float[node.width];if(node.taps>1)history[i]=new float[(node.taps-1)*node.inputs];largest=Math.max(largest,node.inputs);}
            root=new float[sensors+muscles];all=new float[total];scratch=new float[largest];
            Draw w=new Draw(bytes,53);
            for(Region node:regions){double limit=Math.sqrt(6.0/(node.inputs*node.taps+node.width));
                for(int i=0;i<node.inputs*node.taps*node.width;i++)weights[node.start+i]=(float)((2*w.unit()-1)*limit);}
        }
        // Same Ganglion accumulation order; read the original weight array by offset.
        // Reuse fixed-size input/output buffers rather than allocating per region per tick.
        static void dense(float[] input,int channels,int units,float[] weights,int start,float[] out){
            Arrays.fill(out,0);
            for(int channel=0;channel<channels;channel++){
                float value=input[channel];int kernel=start+channel*units;
                for(int k=0;k<units;k++)out[k]+=value*weights[kernel+k];
            }
            int bias=start+channels*units;for(int k=0;k<units;k++)out[k]+=weights[bias+k];
        }
        public float[] act(float[] input){float[] result=new float[muscles];actInto(input,result);return result;}
        public void actInto(float[] input,float[] output){
            if(input.length!=sensors||output.length!=muscles)throw new IllegalArgumentException("channel width");
            System.arraycopy(input,0,root,0,sensors);System.arraycopy(previous,0,root,sensors,muscles);
            System.arraycopy(root,0,all,0,root.length);int used=root.length;
            for(int i=0;i<regions.size();i++){
                Region n=regions.get(i);float[] in=n.parent==-2?all:n.parent<0?root:values[n.parent];
                if(n.extra>=0){float[] extra=values[n.extra];System.arraycopy(in,0,scratch,0,in.length);System.arraycopy(extra,0,scratch,in.length,extra.length);in=scratch;}
                float[] value=values[i];
                if(n.taps==1)dense(in,n.inputs,n.width,weights,n.start,value);
                else{
                    // Causal Conv1D: one time axis, all input channels, three
                    // shared kernel taps across the current and previous control ticks.
                    Arrays.fill(value,0);float[] past=history[i];
                    for(int tap=0;tap<n.taps;tap++)for(int ch=0;ch<n.inputs;ch++){
                        float sample=tap==0?in[ch]:past[(tap-1)*n.inputs+ch];int kernel=n.start+(tap*n.inputs+ch)*n.width;
                        for(int k=0;k<n.width;k++)value[k]+=sample*weights[kernel+k];
                    }
                    int bias=n.start+n.inputs*n.taps*n.width;for(int k=0;k<n.width;k++)value[k]+=weights[bias+k];
                    System.arraycopy(past,0,past,n.inputs,past.length-n.inputs);System.arraycopy(in,0,past,0,n.inputs);
                }
                for(int k=0;k<value.length;k++){double v=value[k];value[k]=(float)switch(n.activation){case "linear"->Math.max(-4,Math.min(4,v));case "sin"->Math.sin(v);case "relu"->Math.max(0,Math.min(4,v));case "sigmoid"->1/(1+Math.exp(-Math.max(-20,Math.min(20,v))));default->Math.tanh(v);};if(!Float.isFinite(value[k]))throw new IllegalStateException("Nonfinite brain");}
                activity[i]=value;if(i<regions.size()-1){System.arraycopy(value,0,all,used,value.length);used+=value.length;}
            }
            System.arraycopy(values[values.length-1],0,previous,0,muscles);System.arraycopy(previous,0,output,0,muscles);
        }
        public Policy edited(byte[] bytes,List<Spec> graph,float[] champion){
            Policy next=new Policy(bytes,sensors,muscles,graph);List<Spec> old=specs();
            for(int i=0;i<Math.min(old.size(),graph.size());i++){Region a=regions.get(i),q=next.regions.get(i);if(old.get(i).equals(graph.get(i))&&a.inputs==q.inputs)System.arraycopy(champion,a.start,next.weights,q.start,a.parameters());}
            // Output consumes the concatenation of every region. Preserve the
            // matching blocks even if the graph grew; unmatched blocks stay genetic.
            Region a=regions.get(regions.size()-1),q=next.regions.get(next.regions.size()-1);int channels=sensors+muscles;
            System.arraycopy(champion,a.start,next.weights,q.start,channels*muscles);
            int ai=channels,qi=channels;
            for(int i=0;i<Math.min(old.size(),graph.size());i++){Spec x=old.get(i),y=graph.get(i);if(x.equals(y))System.arraycopy(champion,a.start+ai*muscles,next.weights,q.start+qi*muscles,x.width*muscles);ai+=x.width;qi+=y.width;}
            System.arraycopy(champion,a.start+a.inputs*muscles,next.weights,q.start+q.inputs*muscles,muscles);return next;
        }
        public void reset(){Arrays.fill(previous,0);for(float[] v:values)Arrays.fill(v,0);for(float[] v:history)if(v!=null)Arrays.fill(v,0);Arrays.fill(activity,null);}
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
    public record Saved(byte[] genome,float[] weights,List<Spec> graph){}
    public static void save(Path p,byte[] bytes,float[] weights)throws IOException{save(p,bytes,weights,Policy.genetic(bytes));}
    public static void save(Path p,byte[] bytes,float[] weights,List<Spec> graph)throws IOException{
        if(bytes.length<1||bytes.length>4096||weights.length>100000)throw new IOException("Champion size");
        Path dir=p.toAbsolutePath().getParent();Files.createDirectories(dir);Path tmp=Files.createTempFile(dir,"genefall-",".tmp");
        try{try(var out=new DataOutputStream(Files.newOutputStream(tmp))){out.writeInt(0x47464c35);out.writeInt(bytes.length);out.write(bytes);out.writeInt(graph.size());for(Spec s:graph){out.writeInt(s.parent);out.writeInt(s.extra);out.writeInt(s.width);out.writeUTF(s.activation);out.writeInt(s.taps);}out.writeInt(weights.length);for(float w:weights){if(!Float.isFinite(w))throw new IOException("Nonfinite weight");out.writeFloat(w);}}
            try{Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,p,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    public static Saved load(Path p)throws IOException{
        if(Files.size(p)>500000)throw new IOException("Champion too large");
        try(var in=new DataInputStream(Files.newInputStream(p))){int version=in.readInt();if(version!=0x47464c33&&version!=0x47464c34&&version!=0x47464c35)throw new IOException("Champion uses an older anatomy format; grow and train a new specimen.");
            int n=in.readInt();if(n<1||n>4096)throw new IOException("Genome size");byte[] bytes=in.readNBytes(n);if(bytes.length!=n)throw new EOFException();
            List<Spec> graph;if(version==0x47464c33)graph=Policy.genetic(bytes);else{int count=in.readInt();if(count<1||count>24)throw new IOException("Graph count");var specs=new ArrayList<Spec>();for(int i=0;i<count;i++)specs.add(new Spec(in.readInt(),in.readInt(),in.readInt(),in.readUTF(),version==0x47464c35?in.readInt():1));graph=List.copyOf(specs);}
            int m=in.readInt();if(m<1||m>100000)throw new IOException("Weight count");float[] w=new float[m];for(int i=0;i<m;i++){w[i]=in.readFloat();if(!Float.isFinite(w[i]))throw new IOException("Nonfinite weight");}
            if(in.read()!=-1)throw new IOException("Trailing champion data");return new Saved(bytes,w,graph);}
    }
}
