package ganglion;

import java.util.*;

/** Shared, tick-addressed histories of delay input sources. No copy of immutable frame tensors.
 * Only requested sources retain history. An explicit budget prevents runaway graph RAM use. */
final class DelayMemory {
    static final int MAX_MS=10000;
    static final long DEFAULT_BUDGET=128L*1024*1024;
    static String setting(int millis){return "delay-ms:"+Math.max(1,Math.min(MAX_MS,millis));}
    static int requested(Engine.Node n,int blockMs){
        if(n.file().isBlank())return blockMs; // legacy projects: exactly one block
        if(!n.file().startsWith("delay-ms:"))throw new IllegalArgumentException("Invalid delay duration");
        int ms=Integer.parseInt(n.file().substring(9));
        if(ms<1||ms>MAX_MS)throw new IllegalArgumentException("Invalid delay duration");
        return ms;
    }
    static int blocks(Engine.Node n,int blockMs){
        return Math.max(1,Math.min(MAX_MS/blockMs,(int)Math.round(requested(n,blockMs)/(double)blockMs)));
    }
    static Engine.Node randomize(Engine.Node n,Random random){return n.config(n.units(),n.activation(),setting(1+random.nextInt(MAX_MS)),n.ingest());}
    record Block(float[] values,int[] shape,boolean audio){
        long bytes(){return 64L+4L*(values.length+shape.length);}
    }
    static final class History{
        final LinkedHashMap<Long,Block> blocks=new LinkedHashMap<>();
        long bytes,started;
        int depth;
        History(long tick){started=tick;}
        void trim(long oldest,long limit){
            var it=blocks.entrySet().iterator();
            while(it.hasNext()){
                var entry=it.next();
                if(entry.getKey()>=oldest&&bytes<=limit)break;
                bytes-=entry.getValue().bytes();it.remove();
            }
        }
    }
    final long budget;
    final Map<String,History> histories=new HashMap<>();
    int blockMs;
    DelayMemory(){this(DEFAULT_BUDGET);}
    DelayMemory(long budget){this.budget=budget;}
    void clear(){histories.clear();blockMs=0;}
    void prepare(List<Engine.Node> nodes,int interval,long tick){
        if(blockMs!=interval){clear();blockMs=interval;}
        Map<String,Integer> wanted=new HashMap<>();
        for(var n:nodes)if(n.kind().equals("Delay")&&n.input()!=null)wanted.merge(n.input(),blocks(n,interval),Math::max);
        histories.keySet().retainAll(wanted.keySet());
        for(var entry:wanted.entrySet()){
            History h=histories.computeIfAbsent(entry.getKey(),id->new History(tick));
            h.depth=entry.getValue();
        }
        long share=share();
        for(History h:histories.values())h.trim(tick-h.depth,share);
    }
    long share(){return budget/Math.max(1,histories.size());}
    Block read(Engine.Node n,long tick){
        History h=histories.get(n.input());
        return h==null?null:h.blocks.get(tick-blocks(n,blockMs));
    }
    Block latest(String id){
        History h=histories.get(id);if(h==null)return null;
        Block last=null;for(Block b:h.blocks.values())last=b;return last;
    }
    boolean missing(Engine.Node n,long tick){
        History h=histories.get(n.input());
        return h!=null&&tick-blocks(n,blockMs)>=h.started&&read(n,tick)==null;
    }
    void commit(long tick,Map<String,float[]> values,Map<String,int[]> shapes,Map<String,SampleStream.Stamp> stamps){
        long share=share();
        for(var entry:histories.entrySet()){
            String id=entry.getKey();History h=entry.getValue();
            float[] v=values.get(id);int[] shape=shapes.get(id);
            if(v!=null&&shape!=null){
                Block b=new Block(v,shape,stamps.containsKey(id));
                Block previous=h.blocks.put(tick,b);if(previous!=null)h.bytes-=previous.bytes();
                h.bytes+=b.bytes();
            }
            h.trim(tick+1-h.depth,share);
        }
    }
    long retainedBytes(){return histories.values().stream().mapToLong(h->h.bytes).sum();}
}
