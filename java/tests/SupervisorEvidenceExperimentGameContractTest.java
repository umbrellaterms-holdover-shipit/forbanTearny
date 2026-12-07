package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorEvidenceExperimentGameContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        expect(IllegalArgumentException.class,()->new EvidenceExperimentGame(1,List.of(1,1),List.of(2),(q,w)->SparseEvidence.Judgment.VALID));
        var g=new EvidenceExperimentGame(1,List.of(1,2),List.of(3),(q,w)->SparseEvidence.Judgment.VALID);
        var snapshot=g.getObservations();g.step();g.step();check(snapshot.isEmpty()&&g.getObservations().size()==2&&g.getStepCount()==2,"Snapshot or acquisition count wrong");
        expect(UnsupportedOperationException.class,()->g.getObservations().clear());
        var bad=new EvidenceExperimentGame(1,List.of(1),List.of(2),(q,w)->null);
        try{bad.step();throw new AssertionError("Null oracle accepted");}catch(IllegalArgumentException|IllegalStateException expected){}
        check(bad.getStepCount()==0&&bad.getObservations().isEmpty(),"Failed oracle changed state");
        System.out.println("Supervisor acceptance passed; experiment-observations");
    }
}
