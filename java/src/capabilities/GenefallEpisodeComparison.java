package capabilities;
import java.util.*;

/** Matched fixed-condition episode comparisons; never fabricates physical results. */
public final class GenefallEpisodeComparison {
    private GenefallEpisodeComparison(){}
    public record Episode(String condition,int repeat,double score,double progress,boolean completed){
        public Episode{
            if(condition==null||condition.isBlank()||condition.length()>128||repeat<0||
                !Double.isFinite(score)||!Double.isFinite(progress))throw new IllegalArgumentException("Invalid episode");
        }
    }
    public record Pair(String condition,int repeat,double scoreDelta,double progressDelta){}
    public record Summary(List<Pair> pairs,int unmatched,int incomplete,int improved){
        public Summary{pairs=List.copyOf(pairs);}
        public double meanScoreDelta(){return pairs.stream().mapToDouble(Pair::scoreDelta).average().orElse(Double.NaN);}
    }
    private record Key(String condition,int repeat){}
    private static Map<Key,Episode> index(List<Episode> episodes){
        if(episodes.size()>4096)throw new IllegalArgumentException("Episode cap");
        Map<Key,Episode> result=new HashMap<>();
        for(Episode e:episodes)if(result.putIfAbsent(new Key(e.condition(),e.repeat()),e)!=null)
            throw new IllegalArgumentException("Duplicate episode condition");
        return result;
    }
    public static Summary compare(List<Episode> baseline,List<Episode> champion){
        Map<Key,Episode> a=index(baseline),b=index(champion);
        Set<Key> keys=new TreeSet<>(Comparator.comparing(Key::condition).thenComparingInt(Key::repeat));
        keys.addAll(a.keySet());keys.addAll(b.keySet());
        List<Pair> pairs=new ArrayList<>();int unmatched=0,incomplete=0,improved=0;
        for(Key k:keys){
            Episode x=a.get(k),y=b.get(k);
            if(x==null||y==null){unmatched++;continue;}
            if(!x.completed()||!y.completed()){incomplete++;continue;}
            double score=y.score()-x.score(),progress=y.progress()-x.progress();
            if(!Double.isFinite(score)||!Double.isFinite(progress))throw new IllegalArgumentException("Episode delta overflow");
            pairs.add(new Pair(k.condition(),k.repeat(),score,progress));if(score>0)improved++;
        }
        return new Summary(pairs,unmatched,incomplete,improved);
    }
}
