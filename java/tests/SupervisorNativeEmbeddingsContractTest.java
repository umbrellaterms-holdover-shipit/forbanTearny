package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeEmbeddingsContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var k=new NativeKeflex();var m=NativeEmbeddings.map(k,"water\nstone\nwater\nriver",8,0,"euclidean");
        var d=(List<?>)m.get("distances");var n=(List<?>)m.get("neighbors");check(n!=null&&n.size()==4,"Missing neighbor ordering");
        for(int i=0;i<4;i++){var row=(List<?>)n.get(i);check(row.size()==3&&new HashSet<>(row).size()==3&&!row.contains(i),"Invalid neighbor indices");double prev=-1;int prior=-1;
        for(Object item:row){int j=((Number)item).intValue();double distance=((Number)((List<?>)d.get(i)).get(j)).doubleValue();check(distance>=prev&&(!(distance==prev)||j>prior),"Wrong neighbor order");prev=distance;prior=j;}}
        check(((List<?>)n.get(0)).get(0).equals(2),"Identical words not nearest");
        expect(IllegalArgumentException.class,()->NativeEmbeddings.map(k,"a\nb",8,0,"unknown"));
        System.out.println("Supervisor acceptance passed; embedding-neighbors");
    }
}
