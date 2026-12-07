package capabilities;
import java.util.*;
import capabilities.GenefallBrain.Spec;
import capabilities.GenefallBrain.Wire;

public final class SharedGraphTest {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static void cycle(Runnable action){try{action.run();throw new AssertionError("cycle accepted");}catch(IllegalArgumentException expected){}}
    public static void main(String[] args){
        Random r=new Random(1871);
        for(int trial=0;trial<100;trial++){
            int n=1+r.nextInt(40);boolean[][] adjacency=new boolean[n][n];
            List<List<Integer>> edges=new ArrayList<>();
            for(int i=0;i<n;i++){var deps=new ArrayList<Integer>();for(int j=0;j<n;j++)if(r.nextInt(8)==0){deps.add(j);adjacency[i][j]=true;}edges.add(deps);adjacency[i][i]=true;}
            // Independent transitive closure oracle, including zero-length paths.
            for(int k=0;k<n;k++)for(int i=0;i<n;i++)for(int j=0;j<n;j++)adjacency[i][j]|=adjacency[i][k]&&adjacency[k][j];
            for(int i=0;i<n;i++){
                Set<Integer> closure=GraphTraversal.closure(List.of(i),edges::get);
                for(int j=0;j<n;j++){
                    check(GraphTraversal.reaches(i,j,new HashSet<>(),edges::get)==adjacency[i][j],"reachability");
                    check(closure.contains(j)==adjacency[i][j],"closure");
                }
            }
        }
        int[][] edges={{2,1},{},{1},{}};
        check(Arrays.equals(GraphTraversal.order(4,i->edges[i]),new int[]{1,2,0,3}),"stable DFS order");
        cycle(()->GraphTraversal.order(2,i->new int[]{1-i}));
        var graph=List.of(new Spec(-1,-1,1,"sensor"),
            new Spec(-1,-1,2,"tanh").withWires(List.of(new Wire(0,false),new Wire(2,true))),
            new Spec(-1,-1,2,"linear").withWires(List.of(new Wire(1,false))),
            new Spec(-1,-1,1,"muscle").withWires(List.of(new Wire(1,false))),
            new Spec(-1,-1,1,"sensor"));
        check(Arrays.equals(GenefallGraph.reachesMotor(graph),new boolean[]{true,true,true,true,false}),"delayed ancestors count toward survival");
        check(Arrays.equals(GenefallGraph.layoutDepth(graph),new int[]{0,1,2,3,0}),"delay excluded from depth");
        var bad=new ArrayList<>(graph);bad.set(1,graph.get(1).withWires(List.of(new Wire(0,false),new Wire(2,false))));
        cycle(()->GenefallGraph.layoutDepth(bad));
        System.out.println("SharedGraphTest passed");
    }
}
