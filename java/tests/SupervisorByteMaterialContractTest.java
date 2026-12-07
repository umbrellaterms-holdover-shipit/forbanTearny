package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorByteMaterialContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var e=ByteMaterial.class.getMethod("entropy",byte[].class,int.class,int.class);
        var p=ByteMaterial.class.getMethod("entropyProfile",byte[].class,int.class,int.class);
        byte[] x={0,0,0,0,0,1,2,3};
        near(((Number)e.invoke(null,x,0,4)).doubleValue(),0);
        near(((Number)e.invoke(null,x,4,8)).doubleValue(),2);
        near(((Number)e.invoke(null,x,0,0)).doubleValue(),0);
        double[] v=(double[])p.invoke(null,x,4,4);
        check(v.length==2,"Profile must contain two complete windows");near(v[0],0);near(v[1],2);
        check(Arrays.equals(x,new byte[]{0,0,0,0,0,1,2,3}),"Mutated material");
        System.out.println("Supervisor acceptance passed; byte-entropy");
    }
}
