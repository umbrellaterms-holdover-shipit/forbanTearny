package ganglion;

import java.util.*;
import java.io.IOException;

/** Global selection is a live experiment, not an immediate reward-function
 * comparison. Only same-shape rewires or new identity-initialized branches
 * are proposed; actual human interaction is observed after the change. */
final class GraphEvolution {
    static final int WINDOW=96;
    record Candidate(List<Engine.Node> nodes,Map<String,LinearLayer> weights,String description){}
    static boolean wins(GraphReward.Epoch baseline,GraphReward.Epoch candidate){
        return baseline.ticks()>=WINDOW&&candidate.ticks()>=WINDOW
            &&candidate.rate()>baseline.rate()+.005;
    }
    static Candidate propose(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,Set<String> protect,
                             boolean grow,Random random)throws IOException{
        var index=GraphFixer.index(nodes);var targets=new ArrayList<Engine.Node>();
        for(var n:nodes)if(Engine.trainable(n.kind())&&n.input()!=null&&n.extraInputs().isEmpty()
            &&!protect.contains(n.id())&&weights.containsKey(n.id())&&Engine.argumentRoot(n.id(),index)==null
            &&frame.values().containsKey(n.input())&&!frame.errors().containsKey(n.id()))targets.add(n);
        Collections.shuffle(targets,random);
        for(var n:targets){
            int[] shape=frame.shapes().get(n.input());if(shape==null)continue;
            if(grow&&nodes.size()<497&&shape.length>=2&&shape[shape.length-1]<=32&&random.nextBoolean()){
                int c=shape[shape.length-1];float[] w=new float[(c+1)*c];
                for(int i=0;i<c;i++)w[i*c+i]=1;
                // A small perturbation gives the user a genuinely different
                // behavior while avoiding a randomly initialized bottleneck.
                w[random.nextInt(c*c)]+=(float)(random.nextGaussian()*.03);
                var inserted=new Engine.Node(UUID.randomUUID().toString(),"Dense",0,0,c,"linear","",false,n.input());
                inserted=GraphGrowth.place(inserted,n,nodes,random);
                var next=new ArrayList<Engine.Node>();for(var old:nodes)next.add(old.id().equals(n.id())?old.wire(inserted.id()):old);
                next.add(inserted);
                return new Candidate(GraphReward.install(next,random),Map.of(inserted.id(),GraphCondense.dense(c,c,w)),"Explore a new learned stage");
            }
            var alternatives=new ArrayList<Engine.Node>();
            for(var source:nodes)if(!source.id().equals(n.id())&&!source.id().equals(n.input())&&!GraphReward.mixer(source)
                &&Arrays.equals(shape,frame.shapes().get(source.id()))&&!frame.errors().containsKey(source.id())
                &&!Engine.dependsOn(source.id(),n.id(),index,new HashSet<>())&&Engine.canWire(nodes,source.id(),n.id())
                &&Engine.argumentRoot(source.id(),index)==null)alternatives.add(source);
            if(alternatives.isEmpty())continue;
            var source=alternatives.get(random.nextInt(alternatives.size()));
            var next=new ArrayList<Engine.Node>();for(var old:nodes)next.add(old.id().equals(n.id())?old.wire(source.id()):old);
            return new Candidate(GraphReward.install(next,random),Map.of(),"Explore alternative input wiring");
        }
        return null;
    }
}
