package ganglion;

import java.util.*;

/** A real per-layer Mixer with a mandatory microphone input. Reward mixers
 * are control signals, not soundcard playback routes. */
final class GraphReward {
    static final String MARKER="ganglion:reward-mixer";
    static boolean mixer(Engine.Node n){return n!=null&&n.kind().equals("Mixer")&&MARKER.equals(n.file());}
    static boolean installed(List<Engine.Node> nodes){return nodes.stream().anyMatch(GraphReward::mixer);}
    static List<Engine.Node> install(List<Engine.Node> original,Random random){
        var nodes=new ArrayList<>(original);
        var mic=nodes.stream().filter(n->n.kind().equals("Microphone")).findFirst().orElse(null);
        if(mic==null){
            mic=new Engine.Node(UUID.randomUUID().toString(),"Microphone",0,0,4800,"linear","",false,null);
            if(!nodes.isEmpty())mic=GraphGrowth.place(mic,nodes.get(0),nodes,random);
            nodes.add(mic);
        }
        String micId=mic.id();
        Map<String,Engine.Node> index=GraphFixer.index(nodes);
        Set<String> used=new HashSet<>();
        for(int i=0,limit=nodes.size();i<limit;i++){
            var n=nodes.get(i);if(!Engine.trainable(n.kind()))continue;
            String old=Engine.refNode(n.learning().reward());
            var bus=index.get(old);
            if(mixer(bus)&&used.add(bus.id())){
                if(!Objects.equals(bus.input(),micId)){
                    var extras=bus.extraInputs().stream().filter(id->!id.equals(micId)).toList();
                    nodes.set(nodes.indexOf(bus),bus.wire(micId).extras(extras));
                }
                continue;
            }
            var extras=new ArrayList<String>();
            if(old!=null&&!old.equals(micId)&&index.containsKey(old)&&!mixer(index.get(old)))extras.add(old);
            if(mixer(bus))extras.addAll(bus.extraInputs().stream().filter(id->!id.equals(micId)).toList());
            var added=new Engine.Node(UUID.randomUUID().toString(),"Mixer",0,0,100,"linear",MARKER,false,micId).extras(extras);
            added=GraphGrowth.place(added,n,nodes,random);nodes.add(added);used.add(added.id());
            nodes.set(i,n.learn(n.learning().reward(Engine.signal(added.id()))));
        }
        nodes.removeIf(n->mixer(n)&&!used.contains(n.id())&&nodes.stream().noneMatch(other->!mixer(other)&&GraphCondense.references(other,n.id())));
        if(nodes.size()>500)throw new IllegalArgumentException("Reward mixers would exceed the 500-node graph limit");
        return List.copyOf(nodes);
    }
    static double microphoneActivity(List<Engine.Node> nodes,Map<String,float[]> values){
        double level=0;
        for(var n:nodes)if(n.kind().equals("Microphone")){
            float[] samples=values.get(n.id());
            if(samples!=null&&samples.length>0)level=Math.max(level,Engine.rms(samples));
        }
        return Math.max(0,Math.min(1,level));
    }
    static double interaction(double rms){return Math.min(1,Math.max(0,(rms-.005)*10));}
    /** The architecture has a lifetime, independent of the UI refresh rate.
     * A changed topology starts a new lifetime, but layout changes do not. */
    record Epoch(long id,long ticks,long healthy,double interaction,double total){
        double rate(){return ticks==0?0:(healthy+interaction)/ticks;}
    }
    static final class Ledger {
        List<Engine.Node> previous=List.of();long id,ticks,healthy;double interaction,total;
        final ArrayDeque<double[]> window=new ArrayDeque<>();
        double windowHealth,windowInteraction,windowMillis;long windowId;
        volatile GraphEvolution.Observation observation=new GraphEvolution.Observation(0,0,0,0,0);
        void clearWindow(){window.clear();windowHealth=windowInteraction=windowMillis=0;observation=new GraphEvolution.Observation(++windowId,0,0,0,0);}
        void sample(boolean valid,double activity,double millis){
            double[] row={valid?1:0,activity,Double.isFinite(millis)?Math.max(0,millis):5000};
            window.addLast(row);windowHealth+=row[0];windowInteraction+=row[1];windowMillis+=row[2];
            if(window.size()>GraphEvolution.WINDOW){var old=window.removeFirst();windowHealth-=old[0];windowInteraction-=old[1];windowMillis-=old[2];}
            int n=window.size();observation=new GraphEvolution.Observation(windowId,n,windowHealth/n,windowInteraction/n,windowMillis/n);
        }
        volatile Epoch current=new Epoch(0,0,0,0,0);
        void tick(List<Engine.Node> nodes,Map<String,float[]> values,Map<String,String> errors){tick(nodes,values,errors,0);}
        void tick(List<Engine.Node> nodes,Map<String,float[]> values,Map<String,String> errors,double millis){
            if(!GraphHistory.layoutOnly(previous,nodes)){previous=List.copyOf(nodes);id++;ticks=healthy=0;interaction=total=0;clearWindow();}
            ticks++;
            boolean valid=nodes.stream().filter(n->Engine.trainable(n.kind())||Set.of("Observe","Muscle Output","Mixer").contains(n.kind())&&!mixer(n)).noneMatch(n->errors.containsKey(n.id()));
            if(valid)healthy++;total++;
            double activity=interaction(microphoneActivity(nodes,values));interaction+=activity;total+=activity;
            sample(valid,activity,millis);current=new Epoch(id,ticks,healthy,interaction,total);
        }
        void reset(){previous=List.of();id++;ticks=healthy=0;interaction=total=0;clearWindow();current=new Epoch(id,0,0,0,0);}
    }
}
