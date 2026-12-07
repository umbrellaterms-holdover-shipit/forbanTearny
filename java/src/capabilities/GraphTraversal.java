package capabilities;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.IntFunction;

/** Dependency graph traversal. Callers choose which wires count as dependencies.
 * In particular, do not treat delayed feedback as an instantaneous edge. */
public final class GraphTraversal {
    private GraphTraversal(){}
    private static <T> boolean walk(T node,Predicate<T> stop,Set<T> seen,
            Function<T,? extends Iterable<T>> dependencies){
        if(node==null)return false;
        if(stop.test(node))return true;
        if(!seen.add(node))return false;
        for(T next:dependencies.apply(node))if(walk(next,stop,seen,dependencies))return true;
        return false;
    }
    public static <T> boolean reaches(T start,T target,Set<T> seen,
            Function<T,? extends Iterable<T>> dependencies){
        return walk(start,target::equals,seen,dependencies);
    }
    /** The closure includes roots, and terminates even in cyclic graphs. */
    public static <T> Set<T> closure(Iterable<T> roots,Function<T,? extends Iterable<T>> dependencies){
        Set<T> seen=new LinkedHashSet<>();
        for(T root:roots)walk(root,n->false,seen,dependencies);
        return seen;
    }
    /** Stable dependency-first DFS order, with root and wire order preserved. */
    public static int[] order(int count,IntFunction<int[]> dependencies){
        int[] marks=new int[count],out=new int[count];int used=0;
        for(int i=0;i<count;i++)used=visit(i,marks,out,used,dependencies);
        return out;
    }
    private static int visit(int node,int[] marks,int[] out,int used,IntFunction<int[]> dependencies){
        if(marks[node]==2)return used;
        if(marks[node]==1)throw new IllegalArgumentException("Instantaneous cycle");
        marks[node]=1;
        for(int p:dependencies.apply(node))used=visit(p,marks,out,used,dependencies);
        marks[node]=2;out[used++]=node;return used;
    }
}
