package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeWordGardenContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var feedback=List.of(Map.entry("cat",true),Map.entry("cat",true));
        var model=NativeWordGarden.wordModel(List.of("cat"),feedback,1,Integer.MAX_VALUE);
        check(model.get("^").get("c")>4_000_000_000.0,"Feedback overflow");
        expect(UnsupportedOperationException.class,()->model.get("^").put("x",1.0));
        var a=NativeWordGarden.proposeWord(model,new Random(3),3,3,10);
        check("cat".equals(a),"Original spelling path broken");
        var penalty=NativeWordGarden.wordModel(List.of("cat"),List.of(Map.entry("cat",false)),1,1);
        near(penalty.get("^").get("c"),.5);
        System.out.println("Supervisor acceptance passed; word-feedback");
    }
}
