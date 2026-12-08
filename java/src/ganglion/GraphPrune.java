package ganglion;

import java.util.*;

/** Activity-aware pruning without replacement, followed by removal of dangling edges. */
final class GraphPrune {
    record Result(List<Engine.Node> nodes,Set<String> removed){}
    static boolean eligible(Engine.Node n,boolean all){
        return all||Set.of("Dense","Conv1D","Conv2D","GRU").contains(n.kind());
    }
    static Result random(List<Engine.Node> original,int count,boolean all,Random random){
        ArrayList<Engine.Node> candidates=new ArrayList<>();
        for(Engine.Node n:original)if(eligible(n,all))candidates.add(n);
        if(count<1||count>candidates.size())
            throw new IllegalArgumentException("Requested "+count+" removals, but only "+candidates.size()+" eligible nodes are present.");
        Collections.shuffle(candidates,random);
        Set<String> removed=new LinkedHashSet<>();
        for(int i=0;i<count;i++)removed.add(candidates.get(i).id());
        return remove(original,removed);
    }
    /**
     * Relative peak-to-peak variation, not volume. For a time/channel tensor,
     * measure each channel separately: static differences between channels are
     * not evidence of changing activity. An unmeasured/invalid signal is unknown.
     * Evaluated only on request, never in the audio tick.
     */
    static double variation(float[] values,int[] shape){
        if(values==null||values.length==0)return Double.POSITIVE_INFINITY;
        int channels=shape!=null&&shape.length==2&&shape[0]>0&&shape[1]>0&&(long)shape[0]*shape[1]==values.length?shape[1]:1;
        double largest=0;
        for(int c=0;c<channels;c++){
            float min=Float.POSITIVE_INFINITY,max=Float.NEGATIVE_INFINITY;
            for(int i=c;i<values.length;i+=channels){
                float v=values[i];if(!Float.isFinite(v))return Double.POSITIVE_INFINITY;
                min=Math.min(min,v);max=Math.max(max,v);
            }
            double scale=Math.max(Math.abs((double)min),Math.abs((double)max));
            double range=scale==0?0:((double)max-min)/scale;
            largest=Math.max(largest,range);
        }
        return largest;
    }
    static Result flatFirst(List<Engine.Node> original,int count,boolean all,Engine.Frame frame,Random random){return flatFirst(original,count,all,frame,random,Set.of());}
    static Result flatFirst(List<Engine.Node> original,int count,boolean all,Engine.Frame frame,Random random,Set<String> protectedNodes){
        ArrayList<Engine.Node> candidates=new ArrayList<>();
        for(Engine.Node n:original)if(eligible(n,all)&&!protectedNodes.contains(n.id()))candidates.add(n);
        if(count<1||count>candidates.size())
            throw new IllegalArgumentException("Requested "+count+" removals, but only "+candidates.size()+" eligible nodes are present.");
        // Shuffle first: stable sorting gives random tie-breaking, including entirely
        // unmeasured graphs, without assigning an unavailable signal zero variation.
        Collections.shuffle(candidates,random);
        Map<String,Double> scores=new HashMap<>();
        for(Engine.Node n:candidates){
            double score=Double.POSITIVE_INFINITY;
            if(frame!=null&&!frame.errors().containsKey(n.id())){
                float[] values=frame.values().get(n.id());
                if(values!=null)score=variation(values,frame.shapes().get(n.id()));
                else score=variation(frame.callableOutputs().get(n.id()),null);
            }
            scores.put(n.id(),score);
        }
        candidates.sort(Comparator.comparingDouble(n->scores.get(n.id())));
        Set<String> removed=new LinkedHashSet<>();
        for(int i=0;i<count;i++)removed.add(candidates.get(i).id());
        return remove(original,removed);
    }
    static Result remove(List<Engine.Node> original,Set<String> ids){
        // HashSet accepts null for lookups of absent connections; immutable Set.of does not.
        Set<String> removed=new HashSet<>(ids);
        ArrayList<Engine.Node> result=new ArrayList<>();
        for(Engine.Node n:original){
            if(removed.contains(n.id()))continue;
            if(removed.contains(n.input()))n=n.wire(null);
            List<String> extras=n.extraInputs().stream().filter(id->!removed.contains(id)).toList();
            if(GraphFixer.multi(n)&&n.input()==null&&!extras.isEmpty()){
                n=n.wire(extras.get(0));extras=extras.subList(1,extras.size());
            }
            if(!extras.equals(n.extraInputs()))n=n.extras(extras);
            if(removed.contains(Engine.refNode(n.function())))n=n.function(null);
            if(removed.contains(Engine.refNode(n.learning().reward())))n=n.learn(n.learning().reward(null));
            if(removed.contains(Engine.refNode(n.learning().mutation())))n=n.learn(n.learning().mutation(null));
            result.add(n);
        }
        return new Result(List.copyOf(result),Set.copyOf(removed));
    }
}
