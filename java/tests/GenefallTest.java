import capabilities.Genefall;
import java.util.*;
public final class GenefallTest {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    public static void main(String[] args){
        var w=new Genefall.World(Genefall.starter());
        check(w.pool.genes.size()==1,"one founder");
        var c=w.chunk(new Genefall.Key(1,0));check(!c.faces().isEmpty(),"surface nets");
        double d=w.density(63,19,4);var a=w.pool.root();var b=w.pool.breed(a,a,a,7);
        check(b!=null&&!Arrays.equals(a.bytes(),b.bytes()),"founder mutation");
        check(w.density(63,19,4)==d,"frozen geography");
        var k=new Genefall.Key(1,0);check(w.plant(100,10,b),"plant");
        var t=w.forests.get(k).get(w.forests.get(k).size()-1);t.age=40;t.nextFruit=0;
        w.tick(1,List.of(k));check(!w.fruits.get(k).isEmpty()&&w.seedCount>0,"fruit and genetic activity");
        check(Arrays.stream(Genefall.SEED_COUNTS).average().orElseThrow()>4,"mean target");
        System.out.println("GenefallTest passed");
    }
}
