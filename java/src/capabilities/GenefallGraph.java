package capabilities;
import capabilities.GenefallBrain.*;
import java.util.*;

/** Explicit Ganglion-style DAG. Sensor and motor blocks are real graph vertices.
 * Dense and causal Conv1D use Ganglion's channel-major kernel/bias layout.
 * No implicit root tensor, motor projection, or all-to-all output wiring. */
public final class GenefallGraph {
    public static final int LIMIT=128;
    final List<Spec> graph;
    final List<Region> regions;
    final int[] starts,counts,order;
    final float[] weights;
    final float[][] activity,values,inputs,history,previous;
    final List<List<Wire>> incoming;
    final int sensors,muscles;
    public GenefallGraph(byte[] bytes,int sensors,int muscles,List<Spec> graph){
        if(graph.isEmpty()||graph.size()>LIMIT||!GenefallBrain.explicit(graph))throw new IllegalArgumentException("Graph node budget");
        this.graph=List.copyOf(graph);this.sensors=sensors;this.muscles=muscles;
        int n=graph.size();starts=new int[n];counts=new int[n];Arrays.fill(starts,-1);
        int ns=0,nm=0;for(Spec s:graph){if(s.activation().equals("sensor"))ns++;if(s.activation().equals("muscle"))nm++;}
        int si=0,mi=0;ArrayList<List<Wire>> cables=new ArrayList<>();int[] widths=new int[n];
        for(int i=0;i<n;i++){
            Spec s=graph.get(i);String k=s.activation();
            if(s.parent()<-1||s.parent()>=n||s.extra()<-1||s.extra()>=n||s.parent()==i||s.extra()==i||s.parent()>=0&&s.parent()==s.extra())throw new IllegalArgumentException("Invalid wire");
            if(k.equals("sensor")){if(!s.wires().isEmpty())throw new IllegalArgumentException("Sensor has no input");starts[i]=si*sensors/ns;counts[i]=(++si)*sensors/ns-starts[i];}
            else if(k.equals("muscle")){starts[i]=mi*muscles/nm;counts[i]=(++mi)*muscles/nm-starts[i];}
            else if(s.width()<1||s.width()>64||s.taps()!=1&&s.taps()!=3||!Set.of("linear","tanh","relu","sigmoid","sin").contains(k))throw new IllegalArgumentException("Invalid processing node");
            List<Wire> wires=s.wires();if(wires.size()>LIMIT*2||new HashSet<>(wires).size()!=wires.size())throw new IllegalArgumentException("Invalid or duplicate cable");
            for(Wire wire:wires){int p=wire.source();if(p<0||p>=n||p==i&&!wire.delayed()||graph.get(p).activation().equals("muscle"))throw new IllegalArgumentException("Invalid cable source");}
            cables.add(wires);widths[i]=GenefallBrain.physical(k)?counts[i]:s.width();
        }
        incoming=List.copyOf(cables);
        ArrayList<Integer> sorted=new ArrayList<>();int[] marks=new int[n];for(int i=0;i<n;i++)visit(i,marks,sorted);
        order=sorted.stream().mapToInt(Integer::intValue).toArray();
        Region[] nodes=new Region[n];values=new float[n][];activity=new float[n][];inputs=new float[n][];history=new float[n][];previous=new float[n][];int offset=0;
        for(int i:order){
            Spec s=graph.get(i);boolean physical=GenefallBrain.physical(s.activation());
            int in=0;for(Wire wire:incoming.get(i))in+=widths[wire.source()];int out=widths[i];
            if(in>8192)throw new IllegalArgumentException("Node exceeds input channel budget");
            int taps=physical?1:s.taps();Region region=new Region(s.parent(),s.extra(),out,in,offset,s.activation(),taps);
            nodes[i]=region;offset+=region.parameters();if(offset>100000)throw new IllegalArgumentException("Graph exceeds weight budget");
            values[i]=new float[out];previous[i]=new float[out];inputs[i]=new float[in];if(taps>1)history[i]=new float[in*(taps-1)];
        }
        regions=List.of(nodes);weights=new float[offset];var d=new GenefallBrain.Draw(bytes,53);
        for(Region node:regions)if(!GenefallBrain.physical(node.activation())){
            double limit=Math.sqrt(6.0/Math.max(1,node.inputs()*node.taps()+node.width()));
            for(int i=0;i<node.inputs()*node.taps()*node.width();i++)weights[node.start()+i]=(float)((d.unit()*2-1)*limit);
        }
    }
    static int width(Region[] nodes,int i){return i<0?0:nodes[i].width();}
    void visit(int i,int[] marks,List<Integer> out){
        if(marks[i]==2)return;if(marks[i]==1)throw new IllegalArgumentException("Instantaneous cycle");marks[i]=1;Spec s=graph.get(i);
        for(Wire wire:incoming.get(i))if(!wire.delayed())visit(wire.source(),marks,out);marks[i]=2;out.add(i);
    }
    void act(float[] sensors,float[] motors){
        Arrays.fill(motors,0);
        for(int i:order){Region n=regions.get(i);float[] out=values[i],in=inputs[i];String kind=n.activation();
            if(kind.equals("sensor"))System.arraycopy(sensors,starts[i],out,0,counts[i]);
            else{
                int off=0;for(Wire wire:incoming.get(i)){float[] v=signal(wire);System.arraycopy(v,0,in,off,v.length);off+=v.length;}
                if(kind.equals("muscle")){
                    for(int k=0;k<out.length;k++){float v=0;int contributors=0;
                        for(Wire wire:incoming.get(i)){float[] input=signal(wire);if(input.length>0){v+=input[k%input.length];contributors++;}}
                        v/=Math.max(1,contributors);out[k]=Float.isFinite(v)?Math.max(0,Math.min(1,v)):0;motors[starts[i]+k]=out[k];
                    }
                }else if(in.length==0)Arrays.fill(out,0);
                else{
                    Arrays.fill(out,0);float[] past=history[i];int channels=in.length,width=out.length;
                    for(int tap=0;tap<n.taps();tap++)for(int ch=0;ch<channels;ch++){
                        float value=tap==0?in[ch]:past[(tap-1)*channels+ch];int kernel=n.start()+(tap*channels+ch)*width;
                        for(int k=0;k<width;k++)out[k]+=value*weights[kernel+k];
                    }
                    int bias=n.start()+channels*n.taps()*width;
                    for(int k=0;k<width;k++){double v=out[k]+weights[bias+k];out[k]=(float)switch(kind){case "linear"->Math.max(-4,Math.min(4,v));case "relu"->Math.max(0,Math.min(4,v));case "sin"->Math.sin(v);case "sigmoid"->1/(1+Math.exp(-Math.max(-20,Math.min(20,v))));default->Math.tanh(v);};if(!Float.isFinite(out[k]))throw new IllegalStateException("Nonfinite neural signal");}
                    if(past!=null){System.arraycopy(past,0,past,channels,past.length-channels);System.arraycopy(in,0,past,0,channels);}
                }
            }
            activity[i]=out;
        }
        for(int i=0;i<values.length;i++)System.arraycopy(values[i],0,previous[i],0,values[i].length);
    }
    float[] signal(Wire wire){return (wire.delayed()?previous:values)[wire.source()];}
    void reset(){for(float[] v:previous)Arrays.fill(v,0);for(float[] v:values)Arrays.fill(v,0);for(float[] v:history)if(v!=null)Arrays.fill(v,0);Arrays.fill(activity,null);}
    // Map exact processing sources and automatically reassigned sensor channels,
    // including corresponding physical channels after anatomy evolution.
    int transfer(GenefallGraph next,float[] champion,int[] oldIndex,Correspondence anatomy){
        int copied=0;for(int i=0;i<next.graph.size();i++){
            int j=oldIndex[i];if(j<0||j>=graph.size())continue;Region a=regions.get(j),b=next.regions.get(i);
            if(GenefallBrain.physical(a.activation())||!a.activation().equals(b.activation())||a.taps()!=b.taps())continue;
            int width=Math.min(a.width(),b.width()),off=0;
            for(Wire wire:next.incoming.get(i)){
                int src=wire.source(),original=oldIndex[src],oldOff=-1,scan=0;
                if(original>=0)for(Wire oldWire:incoming.get(j)){
                    if(oldWire.source()==original&&oldWire.delayed()==wire.delayed()){oldOff=scan;break;}
                    scan+=regions.get(oldWire.source()).width();
                }
                int len=next.regions.get(src).width();
                for(int k=0;k<len;k++){
                    int from=k;float sign=1;
                    if(oldOff>=0&&next.graph.get(src).activation().equals("sensor")){
                        int channel=next.starts[src]+k,prior=anatomy==null?channel:anatomy.inputs()[channel];if(anatomy!=null)sign=anatomy.signs()[channel];
                        from=prior<0?-1:prior-starts[original];
                    }
                    for(int tap=0;tap<b.taps();tap++)for(int z=0;z<width;z++){
                        int dest=b.start()+(tap*b.inputs()+off+k)*b.width()+z;
                        if(oldOff>=0&&from>=0&&from<regions.get(original).width()){next.weights[dest]=sign*champion[a.start()+(tap*a.inputs()+oldOff+from)*a.width()+z];copied++;}
                        else if(anatomy!=null)next.weights[dest]=0; // new anatomical channels do not disrupt inherited behavior; deliberate wires use genetic initialization
                    }
                }off+=len;
            }
            for(int k=0;k<width;k++){next.weights[b.start()+b.inputs()*b.taps()*b.width()+k]=champion[a.start()+a.inputs()*a.taps()*a.width()+k];copied++;}
        }return copied;
    }
    /** Reachability is structural, not a claim of actual useful activation. */
    public static boolean[] reachesMotor(List<Spec> graph){
        boolean[] seen=new boolean[graph.size()];ArrayDeque<Integer> queue=new ArrayDeque<>();
        for(int i=0;i<graph.size();i++)if(graph.get(i).activation().equals("muscle")){seen[i]=true;queue.add(i);}
        while(!queue.isEmpty())for(Wire link:graph.get(queue.removeFirst()).wires())if(!seen[link.source()]){seen[link.source()]=true;queue.add(link.source());}
        return seen;
    }
    public static int[] layoutDepth(List<Spec> graph){
        int[] depth=new int[graph.size()];Arrays.fill(depth,-1);boolean[] visiting=new boolean[graph.size()];
        int max=0;for(int i=0;i<depth.length;i++)max=Math.max(max,depth(i,graph,depth,visiting));
        for(int i=0;i<depth.length;i++)if(graph.get(i).activation().equals("muscle"))depth[i]=max+1;
        return depth;
    }
    static int depth(int i,List<Spec> graph,int[] depths,boolean[] visiting){
        if(depths[i]>=0)return depths[i];if(visiting[i])throw new IllegalArgumentException("Instantaneous cycle");
        visiting[i]=true;int d=graph.get(i).activation().equals("sensor")?0:1;
        for(Wire wire:graph.get(i).wires())if(!wire.delayed())d=Math.max(d,depth(wire.source(),graph,depths,visiting)+1);
        visiting[i]=false;return depths[i]=d;
    }
    public static List<Spec> random(byte[] bytes,int count){
        var r=new GenefallBrain.Draw(bytes,0);ArrayList<Spec> g=new ArrayList<>();g.add(new Spec(-1,-1,1,"sensor"));g.add(new Spec(-1,-1,1,"sensor"));
        for(int i=0;i<Math.max(1,Math.min(24,count));i++){int parent=r.pick(g.size()),extra=r.pick(3)==0?r.pick(g.size()):-1;if(parent==extra)extra=-1;
            g.add(new Spec(parent,extra,new int[]{4,8,16,32}[r.pick(4)],new String[]{"linear","tanh","relu","sigmoid","sin"}[r.pick(5)],r.pick(2)==0?1:3));}
        // Every live branch must feed a physical sink. Cover every leaf of the DAG,
        // including an unused sensor, rather than choosing only the final nodes.
        boolean[] used=new boolean[g.size()];for(Spec s:g)for(Wire w:s.wires())used[w.source()]=true;
        ArrayList<Wire> left=new ArrayList<>(),right=new ArrayList<>();
        for(int i=0;i<used.length;i++)if(!used[i]){(left.size()<=right.size()?left:right).add(new Wire(i,false));}
        if(left.isEmpty())left.add(new Wire(g.size()-1,false));if(right.isEmpty())right.add(left.get(0));
        g.add(new Spec(-1,-1,1,"muscle").withWires(left));g.add(new Spec(-1,-1,1,"muscle").withWires(right));
        return List.copyOf(g);
    }
}
