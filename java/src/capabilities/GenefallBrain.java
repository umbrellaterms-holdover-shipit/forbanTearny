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
    public record Joint(int a,int b,V anchorA,V anchorB,V axis,V normal,double limit){}
    public record Body(List<Bone> bones,List<Muscle> muscles,double radius){
        public List<Joint> joints(){ArrayList<Joint> out=new ArrayList<>();for(int i=1;i<bones.size();i++){Bone b=bones.get(i),a=bones.get(b.parent);V d=b.center.sub(a.center);out.add(new Joint(b.parent,i,d.mul(.5),d.mul(-.5),b.axis,d.unit(),1.1));}return List.copyOf(out);}
    }
    /** Unilateral analog muscle. Passive elasticity is separate from active pull. */
    public static double tension(Muscle m,double length,double rate,double signal){
        if(!Double.isFinite(length)||!Double.isFinite(rate)||!Double.isFinite(signal)||length<=0)return 0;
        double activation=Math.max(0,Math.min(1,signal));
        double passive=Math.max(0,(length/m.rest-1)*m.strength*.35);
        double active=activation*m.strength*Math.max(0,Math.min(1,length/(m.rest*.65)));
        return Math.max(0,Math.min(m.strength,passive+active+activation*rate*6));
    }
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
            FileCreature.flip(child,pos,(int)((bits.next(3)+i)%8));
            if(!grow(child).equals(before))return child;
        }
        return null;
    }
    /** New-to-old correspondence. A joint must have a matched parent and
     * compatible attachment direction; unmatched channels are never indexed
     * by coincidence. Root orientation and velocity sensors are invariant. */
    public record Correspondence(int[] bones,int[] muscles,int[] inputs,float[] signs){}
    public static int sensorCount(Body b){return 9+2*(b.bones.size()-1)+b.muscles.size();}
    public static Correspondence correspond(Body old,Body child){
        int[] bones=new int[child.bones.size()],muscles=new int[child.muscles.size()];
        Arrays.fill(bones,-1);Arrays.fill(muscles,-1);bones[0]=0;
        boolean[] used=new boolean[old.bones.size()];used[0]=true;
        for(int i=1;i<bones.length;i++){
            Bone q=child.bones.get(i);int parent=bones[q.parent];if(parent<0)continue;
            V dir=q.center.sub(child.bones.get(q.parent).center).unit();double best=Double.POSITIVE_INFINITY;
            for(int j=1;j<old.bones.size();j++){
                Bone p=old.bones.get(j);if(used[j]||p.parent!=parent)continue;
                V d=p.center.sub(old.bones.get(parent).center).unit();
                if(dir.dot(d)<.85||Math.abs(q.axis.dot(p.axis))<.85)continue;
                double cost=1-dir.dot(d)+q.half.sub(p.half).length()*.25;
                if(cost<best){best=cost;bones[i]=j;}
            }if(bones[i]>=0)used[bones[i]]=true;
        }
        used=new boolean[old.muscles.size()];
        for(int i=0;i<muscles.length;i++){
            Muscle q=child.muscles.get(i);int a=bones[q.a],z=bones[q.b];if(a<0||z<0)continue;
            double best=Double.POSITIVE_INFINITY;
            for(int j=0;j<old.muscles.size();j++){
                Muscle p=old.muscles.get(j);if(used[j]||p.a!=a||p.b!=z)continue;
                // Opposite lever arms are antagonists, not equivalent muscles.
                V axis=child.bones.get(q.b).axis,dir=child.bones.get(q.b).center.sub(child.bones.get(q.a).center).unit();
                V side=axis.cross(dir).unit();double l=q.anchorA.dot(side),r=p.anchorA.dot(side);
                if(l*r<=0)continue;
                double cost=q.anchorA.sub(p.anchorA).length()+q.anchorB.sub(p.anchorB).length();
                if(cost<best){best=cost;muscles[i]=j;}
            }if(muscles[i]>=0)used[muscles[i]]=true;
        }
        int oldSensors=sensorCount(old),newSensors=sensorCount(child);
        int[] inputs=new int[newSensors+muscles.length];Arrays.fill(inputs,-1);float[] signs=new float[inputs.length];Arrays.fill(signs,1);
        for(int i=0;i<9;i++)inputs[i]=i;
        for(int i=1;i<bones.length;i++)if(bones[i]>=0){
            int q=9+2*(i-1),p=9+2*(bones[i]-1);inputs[q]=p;inputs[q+1]=p+1;
            signs[q]=child.bones.get(i).axis.dot(old.bones.get(bones[i]).axis)<0?-1:1;
        }
        int oldStretch=9+2*(old.bones.size()-1),newStretch=9+2*(child.bones.size()-1);
        for(int i=0;i<muscles.length;i++)if(muscles[i]>=0){
            inputs[newStretch+i]=oldStretch+muscles[i];inputs[newSensors+i]=oldSensors+muscles[i];
        }
        return new Correspondence(bones,muscles,inputs,signs);
    }
    public record Inheritance(Policy policy,int matchedBones,int matchedMuscles,int copiedWeights){}
    public static Inheritance inherit(byte[] child,Body before,Body after,Policy old,float[] champion){
        if(old.sensors!=sensorCount(before)||old.muscles!=before.muscles.size()||champion.length!=old.weights.length)throw new IllegalArgumentException("Parent interface");
        Policy next=new Policy(child,sensorCount(after),after.muscles.size(),old.specs());
        Correspondence map=correspond(before,after);int copied=0;
        if(old.network!=null){int[] same=new int[old.specs().size()];for(int i=0;i<same.length;i++)same[i]=i;copied=old.network.transfer(next.network,champion,same,map);return new Inheritance(next,(int)Arrays.stream(map.bones).filter(x->x>=0).count(),(int)Arrays.stream(map.muscles).filter(x->x>=0).count(),copied);}
        int rootOld=old.sensors+old.muscles,rootNew=next.sensors+next.muscles;
        for(int i=0;i<next.regions.size();i++){
            Region p=old.regions.get(i),q=next.regions.get(i);boolean motor=i==next.regions.size()-1;
            boolean rooted=q.parent<0;
            for(int tap=0;tap<q.taps;tap++)for(int ch=0;ch<q.inputs;ch++){
                int from=ch;float sign=1;
                if(rooted){
                    if(ch<rootNew){from=map.inputs[ch];sign=map.signs[ch];}
                    else from=ch-rootNew+rootOld;
                }
                for(int k=0;k<q.width;k++){
                    int out=motor?map.muscles[k]:k;
                    int target=q.start+(tap*q.inputs+ch)*q.width+k;
                    if(from>=0&&from<p.inputs&&out>=0){next.weights[target]=sign*champion[p.start+(tap*p.inputs+from)*p.width+out];copied++;}
                    else if(out>=0)next.weights[target]=0; // new input must not perturb inherited output
                }
            }
            for(int k=0;k<q.width;k++){
                int out=motor?map.muscles[k]:k;
                if(out>=0){next.weights[q.start+q.inputs*q.taps*q.width+k]=champion[p.start+p.inputs*p.taps*p.width+out];copied++;}
            }
        }
        return new Inheritance(next,(int)Arrays.stream(map.bones).filter(x->x>=0).count(),(int)Arrays.stream(map.muscles).filter(x->x>=0).count(),copied);
    }
    // Ganglion RandomGraph: bounded feed-forward choices, interchangeable
    // source, branch probability, trainable layers only. Fresh bytes are an
    // explicit user action; all subsequent choices use the Keflex reader.
    public static List<Spec> randomGraph(byte[] source,int count){
        return growGraph(List.of(),source,count,0);
    }
    public static List<Spec> growGraph(List<Spec> old,byte[] source,int count,int taps){
        if(count<1||count>24||old.size()>24||taps!=0&&taps!=1&&taps!=3)throw new IllegalArgumentException("Graph growth settings");
        Draw r=new Draw(source,0);ArrayList<Spec> graph=new ArrayList<>(old);
        while(count-->0&&graph.size()<24){
            int i=graph.size(),parent=i==0?-1:r.pick(100)<50?r.pick(i+1)-1:i-1;
            int extra=i>1&&r.pick(100)<35?r.pick(i):-1;if(extra==parent)extra=-1;
            graph.add(new Spec(parent,extra,new int[]{4,8,16,32}[r.pick(4)],new String[]{"linear","tanh","relu","sigmoid","sin"}[r.pick(5)],taps==0?(r.pick(2)==0?1:3):taps));
        }return List.copyOf(graph);
    }
    public record Pruned(List<Spec> graph,int[] oldIndices){}
    public static Pruned pruneGraph(List<Spec> old,int remove){
        if(old.size()<2||remove<0||remove>=old.size())throw new IllegalArgumentException("Keep at least one neural region");
        ArrayList<Spec> graph=new ArrayList<>();int[] ids=new int[old.size()-1];
        for(int i=0;i<old.size();i++){if(i==remove)continue;Spec s=old.get(i);
            int a=s.parent==remove?old.get(remove).parent:s.parent,b=s.extra==remove?-1:s.extra;
            if(a==b)b=-1;ids[graph.size()]=i;
            graph.add(new Spec(a>remove?a-1:a,b>remove?b-1:b,s.width,s.activation,s.taps));
        }return new Pruned(List.copyOf(graph),ids);
    }
    public record Wire(int source,boolean delayed){}
    public record Spec(int parent,int extra,int width,String activation,int taps,List<Wire> additional){
        public Spec{additional=List.copyOf(additional);}
        public Spec(int parent,int extra,int width,String activation,int taps){this(parent,extra,width,activation,taps,List.of());}
        public Spec(int parent,int extra,int width,String activation){this(parent,extra,width,activation,1);}
        public List<Wire> wires(){
            ArrayList<Wire> out=new ArrayList<>();if(parent>=0)out.add(new Wire(parent,false));if(extra>=0)out.add(new Wire(extra,false));out.addAll(additional);return List.copyOf(out);
        }
        public Spec withWires(List<Wire> wires){return new Spec(-1,-1,width,activation,taps,wires);}
        public Spec configure(int width,String activation,int taps){return new Spec(parent,extra,width,activation,taps,additional);}
    }
    public record Region(int parent,int extra,int width,int inputs,int start,String activation,int taps){public int parameters(){return physical(activation)?0:(inputs*taps+1)*width;}}
    public static boolean physical(String kind){return kind.equals("sensor")||kind.equals("muscle");}
    public static boolean explicit(List<Spec> graph){return graph.stream().anyMatch(n->physical(n.activation));}
    public static final class Policy {
        public final int sensors,muscles;public final List<Region> regions;public final float[] weights;
        public final float[][] activity;public final float[] previous;
        private final float[][] values;
        private final float[][] history;
        private final float[] root,all,scratch;
        final GenefallGraph network;
        public boolean explicit(){return network!=null;}
        public int processingCount(){return (int)specs().stream().filter(n->!physical(n.activation)).count();}
        public int channelStart(int node){return network==null?-1:network.starts[node];}
        public int channelCount(int node){return network==null?0:network.counts[node];}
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
            if(network!=null)return network.graph;
            return regions.subList(0,regions.size()-1).stream().map(n->new Spec(n.parent,n.extra,n.width,n.activation,n.taps)).toList();
        }
        public Policy(byte[] bytes,int sensors,int muscles){this(bytes,sensors,muscles,genetic(bytes));}
        public Policy(byte[] bytes,int sensors,int muscles,List<Spec> graph){
            if(sensors<1||muscles<1||sensors>256||muscles>64||graph.isEmpty())throw new IllegalArgumentException("Graph size");
            if(GenefallBrain.explicit(graph)){
                this.sensors=sensors;this.muscles=muscles;network=new GenefallGraph(bytes,sensors,muscles,graph);regions=network.regions;weights=network.weights;activity=network.activity;previous=new float[muscles];values=null;history=null;root=all=scratch=null;return;
            }
            network=null;if(graph.size()>24)throw new IllegalArgumentException("Legacy graph size");
            this.sensors=sensors;this.muscles=muscles;ArrayList<Region> out=new ArrayList<>();int start=0;
            for(int i=0;i<graph.size();i++){
                Spec s=graph.get(i);
                if(!s.additional.isEmpty()||s.parent< -1||s.parent>=i||s.extra< -1||s.extra>=i||s.extra>=0&&s.extra==s.parent||s.width<1||s.width>64||s.taps!=1&&s.taps!=3||!Set.of("tanh","sin","relu","sigmoid","linear").contains(s.activation))throw new IllegalArgumentException("Invalid region "+(i+1));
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
            if(network!=null){network.act(input,output);System.arraycopy(output,0,previous,0,muscles);return;}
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
            int[] mapping=new int[graph.size()];for(int i=0;i<mapping.length;i++)mapping[i]=i<specs().size()?i:-1;
            return edited(bytes,graph,champion,mapping);
        }
        public Policy edited(byte[] bytes,List<Spec> graph,float[] champion,int[] oldIndices){
            if(champion.length!=weights.length||oldIndices.length!=graph.size())throw new IllegalArgumentException("Graph mapping");
            Policy next=new Policy(bytes,sensors,muscles,graph);if(network!=null&&next.network!=null){network.transfer(next.network,champion,oldIndices,null);return next;}if(network!=null||next.network!=null)return next;
            List<Spec> old=specs();boolean[] used=new boolean[old.size()];
            for(int i=0;i<graph.size();i++){
                int j=oldIndices[i];if(j<0)continue;if(j>=old.size()||used[j])throw new IllegalArgumentException("Graph mapping");used[j]=true;
                Spec x=old.get(j),y=graph.get(i);Region p=regions.get(j),q=next.regions.get(i);
                int parent=y.parent<0?-1:oldIndices[y.parent],extra=y.extra<0?-1:oldIndices[y.extra];
                if((y.parent<0||parent>=0)&&(y.extra<0||extra>=0)&&x.parent==parent&&x.extra==extra&&x.width==y.width&&x.taps==y.taps&&x.activation.equals(y.activation)&&p.inputs==q.inputs)
                    System.arraycopy(champion,p.start,next.weights,q.start,p.parameters());
            }
            Region p=regions.get(regions.size()-1),q=next.regions.get(next.regions.size()-1);int rootWidth=sensors+muscles;
            System.arraycopy(champion,p.start,next.weights,q.start,rootWidth*muscles);
            int[] offsets=new int[old.size()];int pos=rootWidth;
            for(int i=0;i<old.size();i++){offsets[i]=pos;pos+=old.get(i).width;}
            pos=rootWidth;
            for(int i=0;i<graph.size();i++){
                int j=oldIndices[i];Spec y=graph.get(i);
                if(j>=0&&old.get(j).width==y.width)System.arraycopy(champion,p.start+offsets[j]*muscles,next.weights,q.start+pos*muscles,y.width*muscles);
                else Arrays.fill(next.weights,q.start+pos*muscles,q.start+(pos+y.width)*muscles,0);
                pos+=y.width;
            }
            System.arraycopy(champion,p.start+p.inputs*muscles,next.weights,q.start+q.inputs*muscles,muscles);
            return next;
        }
        public void reset(){Arrays.fill(previous,0);if(network!=null){network.reset();return;}for(float[] v:values)Arrays.fill(v,0);for(float[] v:history)if(v!=null)Arrays.fill(v,0);Arrays.fill(activity,null);}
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
            if(champion.length==0)return;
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
        if(bytes.length<1||bytes.length>4096||weights.length>100000||graph.isEmpty()||graph.size()>GenefallGraph.LIMIT||graph.stream().anyMatch(s->s.wires().size()>GenefallGraph.LIMIT*2))throw new IOException("Champion size");
        Path dir=p.toAbsolutePath().getParent();Files.createDirectories(dir);Path tmp=Files.createTempFile(dir,"genefall-",".tmp");
        try{try(var out=new DataOutputStream(Files.newOutputStream(tmp))){out.writeInt(0x47464c37);out.writeInt(bytes.length);out.write(bytes);out.writeInt(graph.size());for(Spec s:graph){out.writeInt(s.parent);out.writeInt(s.extra);out.writeInt(s.width);out.writeUTF(s.activation);out.writeInt(s.taps);out.writeInt(s.additional.size());for(Wire wire:s.additional){out.writeInt(wire.source);out.writeBoolean(wire.delayed);}}out.writeInt(weights.length);for(float w:weights){if(!Float.isFinite(w))throw new IOException("Nonfinite weight");out.writeFloat(w);}}
            try{Files.move(tmp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,p,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    public static Saved load(Path p)throws IOException{
        if(Files.size(p)>800000)throw new IOException("Champion too large");
        try(var in=new DataInputStream(Files.newInputStream(p))){int version=in.readInt();if(version!=0x47464c33&&version!=0x47464c34&&version!=0x47464c35&&version!=0x47464c36&&version!=0x47464c37)throw new IOException("Champion uses an older anatomy format; grow and train a new specimen.");
            int n=in.readInt();if(n<1||n>4096)throw new IOException("Genome size");byte[] bytes=in.readNBytes(n);if(bytes.length!=n)throw new EOFException();
            List<Spec> graph;if(version==0x47464c33)graph=Policy.genetic(bytes);else{int count=in.readInt();if(count<1||count>(version>=0x47464c36?128:24))throw new IOException("Graph count");var specs=new ArrayList<Spec>();for(int i=0;i<count;i++){
                int a=in.readInt(),z=in.readInt(),width=in.readInt();String activation=in.readUTF();int taps=version>=0x47464c35?in.readInt():1;ArrayList<Wire> wires=new ArrayList<>();
                if(version>=0x47464c37){int k=in.readInt();if(k<0||k>GenefallGraph.LIMIT*2)throw new IOException("Wire count");for(int j=0;j<k;j++)wires.add(new Wire(in.readInt(),in.readBoolean()));}
                specs.add(new Spec(a,z,width,activation,taps,wires));
            }graph=List.copyOf(specs);}
            int m=in.readInt();if(m<0||m>100000||m==0&&version<0x47464c36)throw new IOException("Weight count");float[] w=new float[m];for(int i=0;i<m;i++){w[i]=in.readFloat();if(!Float.isFinite(w[i]))throw new IOException("Nonfinite weight");}
            if(in.read()!=-1)throw new IOException("Trailing champion data");return new Saved(bytes,w,graph);}
    }
}
