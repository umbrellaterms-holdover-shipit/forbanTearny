package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeGraphTraversalContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var g=new NativeGraphTraversal.Graph(List.of("a","b->c","a->b","c"),List.of(new NativeGraphTraversal.Edge("a","b->c"),new NativeGraphTraversal.Edge("a->b","c")),true);
        check(g.bfs("a").shortestPath("b->c").equals(List.of("a","b->c")),"Wrong path");
        check(g.bfs("a").shortestPath("c").isEmpty(),"False connection");
        var loop=new NativeGraphTraversal.Graph(List.of("a"),List.of(new NativeGraphTraversal.Edge("a","a")),false);
        check(loop.neighbors("a").equals(List.of("a")),"Duplicated self-loop");
        expect(IllegalArgumentException.class,()->new NativeGraphTraversal.Graph(List.of("a","b"),List.of(new NativeGraphTraversal.Edge("a","b"),new NativeGraphTraversal.Edge("b","a")),false));
        System.out.println("Supervisor acceptance passed; graph-identity");
    }
}
