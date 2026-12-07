package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorSparseEvidenceContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        int max=Integer.MAX_VALUE;
        near(SparseEvidence.knownPartitionUtility(max,max,0,max),2.0/3);
        near(SparseEvidence.sparseExplorationValue(0,0,0,max),1);
        check(SparseEvidence.sparseExplorationValue(max,max,0,max)>0,"Overflow in exploration value");
        expect(IllegalArgumentException.class,()->SparseEvidence.knownPartitionUtility(-1,2,0,0));
        expect(IllegalArgumentException.class,()->SparseEvidence.sparseExplorationValue(1,-2,0,0));
        System.out.println("Supervisor acceptance passed; sparse-large-counts");
    }
}
