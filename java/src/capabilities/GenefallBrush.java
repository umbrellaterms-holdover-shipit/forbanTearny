package capabilities;

import java.util.*;
import java.util.function.*;

/** Bounded connected brush. Only accepted sites can grow the frontier.
 * Parent is the accepted neighbor that discovered a site, or null for the seed. */
final class GenefallBrush {
    static final int[] LIMITS={1,8,32};
    static int limit(int mode){return LIMITS[Math.floorMod(mode,LIMITS.length)];}
    record Step<T>(T site,T parent){}
    static <T> List<T> walk(T seed,int limit,Function<T,? extends Iterable<T>> neighbors,BiPredicate<T,T> accept){
        if(limit<1||limit>512)throw new IllegalArgumentException("Invalid brush limit");
        var queue=new ArrayDeque<Step<T>>();
        var seen=new HashSet<T>();var accepted=new ArrayList<T>();
        queue.add(new Step<>(Objects.requireNonNull(seed),null));seen.add(seed);
        while(!queue.isEmpty()&&accepted.size()<limit){
            var step=queue.removeFirst();
            if(!accept.test(step.site(),step.parent()))continue;
            accepted.add(step.site());
            if(accepted.size()==limit)break;
            for(T n:neighbors.apply(step.site()))if(seen.add(n))queue.addLast(new Step<>(n,step.site()));
        }
        return List.copyOf(accepted);
    }
}
