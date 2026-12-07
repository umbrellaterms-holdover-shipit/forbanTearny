package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeGeneticsContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var g=new NativeGenetics();g.breed("random",12,50);
        var root=Files.createTempDirectory("genetic-reset");
        try{Path before=root.resolve("before.bin"),mut=root.resolve("mut.bin"),after=root.resolve("after.bin");
        g.save(before);g.mutate(17,22);g.save(mut);
        check(!Arrays.equals(Files.readAllBytes(before),Files.readAllBytes(mut)),"Mutation fixture ineffective");
        var reset=NativeGenetics.class.getMethod("resetMutations");reset.invoke(g);reset.invoke(g);g.save(after);
        check(Arrays.equals(Files.readAllBytes(before),Files.readAllBytes(after)),"Reset failed to restore crossover");
        check(((Number)g.info(0).get("changed_bits")).longValue()==0,"Mutation ledger not reset");
        }finally{cleanup(root);}
        System.out.println("Supervisor acceptance passed; genetic-reset");
    }
}
