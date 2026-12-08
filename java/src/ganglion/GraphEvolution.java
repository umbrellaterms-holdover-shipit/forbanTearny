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
    enum Mutation { CONDENSE, GROW, REWIRE, WEIGHTS, RATE, CADENCE }
    record Observation(long epoch,long ticks,double health,double interaction,double millis){
        double fitness(double budget){
            return health+interaction-.12*Math.log1p(Math.max(0,millis)/Math.max(1,budget));
        }
    }
    record Result(Mutation mutation,String description,String outcome,double delta){}
    /** Explore every available operator, then favor those that earned reward.
     * Unavailable mutations are counted too, so impossible operations do not
     * monopolize the next experiment. All decisions remain outside the graph. */
    static final class Policy {
        final EnumMap<Mutation,Integer> attempts=new EnumMap<>(Mutation.class);
        final EnumMap<Mutation,Double> gains=new EnumMap<>(Mutation.class);
        final ArrayDeque<Result> journal=new ArrayDeque<>();
        Mutation choose(boolean room,Random random){
            Mutation best=null;double highest=Double.NEGATIVE_INFINITY;
            int total=attempts.values().stream().mapToInt(Integer::intValue).sum();
            for(Mutation m:Mutation.values()){
                if(!room&&m==Mutation.GROW)continue;
                int n=attempts.getOrDefault(m,0);
                double score=n==0?10+random.nextDouble():gains.getOrDefault(m,0.0)/n+
                    .12*Math.sqrt(Math.log(total+2.0)/n)+random.nextDouble()*.005;
                if(!room&&m==Mutation.CONDENSE)score+=.08;
                if(score>highest){highest=score;best=m;}
            }
            return best;
        }
        void record(Mutation m,String description,String outcome,double delta){
            double bounded=Double.isFinite(delta)?Math.max(-1,Math.min(1,delta)):-1;
            attempts.merge(m,1,Integer::sum);gains.merge(m,bounded,Double::sum);
            journal.addLast(new Result(m,description,outcome,bounded));
            while(journal.size()>100)journal.removeFirst();
        }
        String report(){
            StringBuilder b=new StringBuilder("Mutation results (this session)\n");
            for(Mutation m:Mutation.values()){
                int n=attempts.getOrDefault(m,0);
                b.append(String.format(Locale.ROOT,"%s: %d attempts, mean gain %+.4f%n",m,n,n==0?0:gains.getOrDefault(m,0.0)/n));
            }
            b.append("\nRecent experiments\n");
            var it=journal.descendingIterator();while(it.hasNext()){
                var e=it.next();b.append(String.format(Locale.ROOT,"%s · %s · %s (%+.4f)%n",e.mutation(),e.description(),e.outcome(),e.delta()));
            }
            return b.toString();
        }
        void clear(){attempts.clear();gains.clear();journal.clear();}
    }
    static boolean wins(Observation baseline,Observation candidate,double budget){
        return baseline.ticks()>=WINDOW&&candidate.ticks()>=WINDOW
            &&candidate.health()+.005>=baseline.health()
            &&candidate.fitness(budget)>baseline.fitness(budget)+.002;
    }
    static Candidate propose(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,Set<String> protect,
                             Mutation mutation,Random random)throws IOException{
        if(mutation==Mutation.CONDENSE)return null;
        if(mutation==Mutation.WEIGHTS||mutation==Mutation.RATE||mutation==Mutation.CADENCE){
            var eligible=new ArrayList<Engine.Node>();
            for(var n:nodes)if(Engine.trainable(n.kind())&&n.learning().enabled()&&!protect.contains(n.id())
                &&!frame.errors().containsKey(n.id())&&weights.containsKey(n.id()))eligible.add(n);
            Collections.shuffle(eligible,random);
            for(var n:eligible){
                var l=n.learning();double rate=l.rate();int cadence=l.every();
                if(mutation==Mutation.WEIGHTS){
                    LinearLayer old=weights.get(n.id());float[] changed=old.weights.clone();
                    if(changed.length==0)continue;
                    int count=Math.min(128,changed.length),start=random.nextInt(changed.length-count+1);
                    for(int i=start;i<start+count;i++)changed[i]+=(float)(Math.max(-1,Math.min(1,random.nextGaussian()))*rate);
                    int[] shape=old.kind.equals("Conv2D")?new int[]{1,1,old.units}:new int[]{old.units};
                    var replacement=new LinearLayer(new LinearLayer.Spec(old.kind,old.channels,old.units,1,shape),changed);
                    return new Candidate(List.copyOf(nodes),Map.of(n.id(),replacement),"Explore delayed weight learning in "+n.kind());
                }
                if(mutation==Mutation.RATE)rate=Math.max(.0001,Math.min(1,rate*(random.nextBoolean()?1.5:1/1.5)));
                else cadence=Math.max(1,Math.min(1000,(int)Math.round(cadence*(random.nextBoolean()?1.5:1/1.5))));
                if(rate==l.rate()&&cadence==l.every())continue;
                var next=new ArrayList<>(nodes);next.set(next.indexOf(n),n.learn(l.config(true,rate,cadence)));
                return new Candidate(List.copyOf(next),Map.of(),String.format(Locale.ROOT,"%s %s: %.4f / %d ticks",mutation,n.kind(),rate,cadence));
            }
            return null;
        }
        return proposeStructure(nodes,weights,frame,protect,mutation==Mutation.GROW,mutation==Mutation.REWIRE,random);
    }
    static Candidate propose(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,Set<String> protect,
                             boolean grow,Random random)throws IOException{
        return proposeStructure(nodes,weights,frame,protect,grow,true,random);
    }
    private static Candidate proposeStructure(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,
                                               Set<String> protect,boolean grow,boolean rewire,Random random)throws IOException{
        var index=GraphFixer.index(nodes);var targets=new ArrayList<Engine.Node>();
        for(var n:nodes)if(Engine.trainable(n.kind())&&n.input()!=null&&n.extraInputs().isEmpty()
            &&!protect.contains(n.id())&&weights.containsKey(n.id())&&Engine.argumentRoot(n.id(),index)==null
            &&frame.values().containsKey(n.input())&&!frame.errors().containsKey(n.id()))targets.add(n);
        Collections.shuffle(targets,random);
        for(var n:targets){
            int[] shape=frame.shapes().get(n.input());if(shape==null)continue;
            if(grow&&nodes.size()<497&&shape.length>=2&&shape[shape.length-1]<=32&&(rewire?random.nextBoolean():true)){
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
            if(!rewire)continue;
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
