package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import static chatterbox.Json.*;

/** Temporary autonomous visitation pressure; never a relevance score or note mutation. */
final class ColonyAttention {
    static final long HALF_LIFE_MS=30*60*1000L;
    static final int MAX_RECORDS=8192;
    static final double MAX_TAINT=8, MIN_TAINT=1.0/64;
    record Mark(double taint,long at){}
    private final Path file;
    private final Clock clock;
    private final int capacity;
    private final LinkedHashMap<String,Mark> marks=new LinkedHashMap<>();
    private boolean dirty;
    ColonyAttention(Path file,Clock clock)throws IOException{this(file,clock,MAX_RECORDS);}
    ColonyAttention(Path file,Clock clock,int capacity)throws IOException{
        if(capacity<1||capacity>MAX_RECORDS)throw new IllegalArgumentException("Invalid attention capacity");
        this.file=file;this.clock=clock;this.capacity=capacity;
        if(Files.isSymbolicLink(file))throw new IOException("Linked attention state excluded");
        if(!Files.exists(file))return;
        try{
            var data=read(file);
            if(n(data,"version",0)!=1||map(data.get("marks")).size()>MAX_RECORDS)throw new IOException("Invalid attention state");
            for(var entry:map(data.get("marks")).entrySet()){
                var row=map(entry.getValue());double value=((Number)row.get("taint")).doubleValue();long at=((Number)row.get("at")).longValue();
                if(!valid(entry.getKey())||!Double.isFinite(value)||value<0||value>MAX_TAINT)throw new IOException("Invalid attention mark");
                marks.put(entry.getKey(),new Mark(value,at));
            }
            prune(clock.millis());
        }catch(RuntimeException ex){throw new IOException("Invalid attention state",ex);}
    }
    private static boolean valid(String path){return path!=null&&!path.isBlank()&&path.length()<=4096;}
    private static double decay(Mark mark,long now){
        if(mark==null)return 0;
        double elapsed=Math.max(0,(double)now-mark.at());
        return mark.taint()*Math.pow(0.5,elapsed/HALF_LIFE_MS);
    }
    synchronized double weight(String path){return 1/(1+decay(marks.get(path),clock.millis()));}
    synchronized Map<String,Double> weights(Collection<String> paths){
        long now=clock.millis();var out=new LinkedHashMap<String,Double>();
        for(String path:paths)out.put(path,1/(1+decay(marks.get(path),now)));
        return out;
    }
    synchronized void visit(String path){
        if(!valid(path))return;
        long now=clock.millis();Mark old=marks.remove(path);
        long at=old==null?now:Math.max(now,old.at());
        marks.put(path,new Mark(Math.min(MAX_TAINT,decay(old,now)+1),at));dirty=true;
        // Evict the oldest touched entry in O(1); sweep expired records at checkpoint.
        if(marks.size()>capacity)marks.remove(marks.keySet().iterator().next());
    }
    private void prune(long now){
        int before=marks.size();
        marks.entrySet().removeIf(e->decay(e.getValue(),now)<MIN_TAINT);
        while(marks.size()>capacity)marks.remove(marks.keySet().iterator().next());
        dirty|=before!=marks.size();
    }
    synchronized Map<String,Double> snapshot(){
        long now=clock.millis();var result=new TreeMap<String,Double>();
        marks.forEach((path,mark)->{double value=decay(mark,now);if(value>=MIN_TAINT)result.put(path,value);});
        return Collections.unmodifiableMap(result);
    }
    synchronized void checkpoint()throws IOException{
        prune(clock.millis());if(!dirty)return;
        if(Files.isSymbolicLink(file))throw new IOException("Linked attention state excluded");
        var rows=obj();marks.forEach((path,mark)->rows.put(path,obj("taint",mark.taint(),"at",mark.at())));
        write(file,obj("version",1,"marks",rows));dirty=false;
    }
    static int pick(Random random,double[] weights){
        if(weights.length==0)throw new IllegalArgumentException("No choices");
        double total=0;for(double w:weights){if(!Double.isFinite(w)||w<=0)throw new IllegalArgumentException("Invalid weight");total+=w;}
        double choice=random.nextDouble()*total;
        for(int i=0;i<weights.length;i++){choice-=weights[i];if(choice<0)return i;}
        return weights.length-1;
    }
    <T> T choose(List<T> values,java.util.function.Function<T,String> path,Random random,boolean ranked){
        var weights=weights(values.stream().map(path).toList());double[] scores=new double[values.size()];
        for(int i=0;i<scores.length;i++)scores[i]=weights.get(path.apply(values.get(i)))/(ranked?i+1:1);
        return values.get(pick(random,scores));
    }
}
