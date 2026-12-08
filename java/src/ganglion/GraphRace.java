package ganglion;

import java.io.IOException;
import java.util.*;

/** Replay only the changed neural region against the same recorded boundary
 * inputs. No live devices, reward calls, state mutation or Python processes. */
final class GraphRace {
    static final long MAX_MACS=40_000_000L;
    static final int MAX_VALUES=1_000_000;
    record Boundary(String before,String after){}
    record Measurement(double beforeMs,double afterMs,double similarity,boolean accepted,String explanation){}
    record Plan(Replay before,Replay after,List<Boundary> boundaries){}
    static final class Replay {
        final Map<String,Engine.Node> index;
        final Map<String,LinearLayer> weights;
        final Set<String> affected;
        final Engine.Frame frame;
        final Map<String,Engine.Tensor> cache=new HashMap<>();
        final Set<String> visiting=new HashSet<>();
        long work;
        Replay(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Set<String> affected,Engine.Frame frame){
            index=GraphFixer.index(nodes);this.weights=weights;this.affected=affected;this.frame=frame;
        }
        Engine.Tensor value(String id)throws IOException{
            if(cache.containsKey(id))return cache.get(id);
            if(!affected.contains(id)){
                float[] v=frame.values().get(id);int[] shape=frame.shapes().get(id);
                if(v==null||shape==null||frame.errors().containsKey(id)||v.length>MAX_VALUES)
                    throw new IOException("No usable recorded input for "+id);
                return new Engine.Tensor(v,shape);
            }
            if(!visiting.add(id))throw new IOException("Changed region contains feedback");
            try{
                var n=index.get(id);var layer=weights.get(id);
                if(n==null||layer==null||!GraphCondense.plain(n,index))throw new IOException("Unsupported replay layer "+id);
                var in=value(n.input());
                if(n.kind().equals("Conv2D"))in=SignalSurface.surface(n,List.of(in.values()),List.of(in.shape()));
                else if(n.kind().equals("Conv1D")&&in.shape().length>2)
                    in=SignalSurface.combine(n.kind(),List.of(in.values()),List.of(in.shape()));
                var spec=LinearLayer.spec(n,in.values(),in.shape());
                if(!layer.matches(spec))throw new IOException("Recorded shape does not match learned weights");
                work+=spec.operations();
                if(work>MAX_MACS||(long)spec.rows()*spec.units()>MAX_VALUES)throw new IOException("Replay exceeds work limit");
                var out=layer.evaluate(in.values(),spec);
                cache.put(id,out);return out;
            }finally{visiting.remove(id);}
        }
        Map<String,Engine.Tensor> run(List<String> outputs)throws IOException{
            cache.clear();visiting.clear();work=0;
            // Count every replaced operation, even a dead leaf. Cached results
            // ensure a shared path is evaluated once rather than per output.
            for(String id:affected)value(id);
            Map<String,Engine.Tensor> result=new LinkedHashMap<>();
            for(String id:outputs)result.put(id,value(id));return result;
        }
    }
    static Plan plan(List<Engine.Node> nodes,Map<String,LinearLayer> weights,GraphCondense.Batch batch,Engine.Frame frame)throws IOException{
        if(frame.ticks()==0||frame.errors().containsKey("runtime"))throw new IOException("Run the graph to record a usable block");
        Map<String,Engine.Node> old=GraphFixer.index(nodes),next=GraphFixer.index(batch.nodes());
        Set<String> changed=new LinkedHashSet<>(batch.weights().keySet());changed.addAll(batch.removed());
        Set<String> before=new LinkedHashSet<>(changed);before.retainAll(old.keySet());
        Set<String> after=new LinkedHashSet<>(changed);after.retainAll(next.keySet());
        List<Boundary> boundaries=new ArrayList<>();
        for(String id:before){
            var consumers=nodes.stream().filter(n->GraphCondense.references(n,id)).toList();
            boolean external=consumers.stream().anyMatch(n->!before.contains(n.id()));
            if(!external&&!consumers.isEmpty())continue;
            if(next.containsKey(id)){boundaries.add(new Boundary(id,id));continue;}
            if(consumers.isEmpty())throw new IOException("Cannot validate removal of a terminal output in runtime mode");
            var n=old.get(id);String substitute=n.input();
            // Bypass is the only permitted removed public boundary: verify all
            // external consumers now receive the original input instead.
            for(var consumer:consumers)if(!before.contains(consumer.id())){
                var replacement=next.get(consumer.id());
                if(replacement==null||!GraphCondense.references(replacement,substitute)
                    ||GraphCondense.references(replacement,id))throw new IOException("Unmatched output boundary");
            }
            boundaries.add(new Boundary(id,substitute));
        }
        if(boundaries.isEmpty())throw new IOException("No observable replay boundary");
        var newWeights=new HashMap<>(weights);newWeights.putAll(batch.weights());
        return new Plan(new Replay(nodes,weights,before,frame),new Replay(batch.nodes(),newWeights,after,frame),List.copyOf(boundaries));
    }
    static List<String> outputs(Plan p,boolean before){return p.boundaries.stream().map(b->before?b.before:b.after).distinct().toList();}
    static double validate(Plan p)throws IOException{
        var old=p.before.run(outputs(p,true));var next=p.after.run(outputs(p,false));double score=1;
        for(var b:p.boundaries){
            var a=old.get(b.before);var c=next.get(b.after);
            if(!Arrays.equals(a.shape(),c.shape()))return 0;
            score=Math.min(score,GraphFactor.score(a.values(),c.values(),a.shape()[a.shape().length-1]));
        }
        return score;
    }
    static volatile float sink;
    static long timed(Replay r,List<String> outputs)throws IOException{
        long start=System.nanoTime();var values=r.run(outputs);long elapsed=System.nanoTime()-start;
        for(var v:values.values())if(v.values().length>0)sink=v.values()[0];
        return elapsed;
    }
    static boolean faster(double before,double after){
        return Double.isFinite(before)&&Double.isFinite(after)&&before>0&&after>=0&&after<before*.95&&before-after>=.005;
    }
    static Measurement compare(List<Engine.Node> nodes,Map<String,LinearLayer> weights,GraphCondense.Batch batch,Engine.Frame frame,double threshold){
        try{
            Plan p=plan(nodes,weights,batch,frame);
            double score=validate(p);if(score<threshold)return new Measurement(0,0,score,false,"Recorded-block output differs");
            var old=outputs(p,true);var next=outputs(p,false);
            // Validate already warmed both paths. Alternate order to reduce
            // bias from JIT, thermal drift and allocation pressure.
            long[] a=new long[3],b=new long[3];
            for(int i=0;i<3;i++){
                if(i%2==0){a[i]=timed(p.before,old);b[i]=timed(p.after,next);}
                else{b[i]=timed(p.after,next);a[i]=timed(p.before,old);}
            }
            Arrays.sort(a);Arrays.sort(b);
            double before=a[1]/1e6,after=b[1]/1e6;
            boolean pass=faster(before,after);
            return new Measurement(before,after,score,pass,pass?"Faster recorded-block replay":"Speed improvement below threshold");
        }catch(IOException|IllegalArgumentException ex){return new Measurement(0,0,0,false,Objects.toString(ex.getMessage(),"Replay unavailable"));}
    }
    static String describe(Measurement m){
        if(m==null)return "";
        return m.beforeMs>0?String.format(Locale.ROOT,"%s · %.3f → %.3f ms · %.2f%% replay similarity",m.explanation,m.beforeMs,m.afterMs,100*m.similarity):m.explanation;
    }
}
