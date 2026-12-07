package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeQuoteAnchorsContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var r=NativeQuoteAnchors.find("fixture","banana\r\nana","ana");
        check(r.matches().size()==3&&r.ambiguous(),"Overlapping match lost");
        check(r.matches().get(0).startOffset()==1&&r.matches().get(1).startOffset()==3&&r.matches().get(2).startLine()==2,"Offset/line mismatch");
        expect(UnsupportedOperationException.class,()->r.matches().clear());
        var c=NativeQuoteAnchors.context("first\r\nsecond\r\nthird",7,13,1,1,false);
        check(c.beforeContext().equals("first\r\n")&&c.matchLine().equals("second\r\n")&&c.afterContext().equals("third"),"Context changed");
        var list=new ArrayList<>(r.matches());var copy=new NativeQuoteAnchors.FindResult("fixture",r.sourceTextSha256(),list,true);list.clear();check(copy.matches().size()==3,"Record aliases mutable input");
        System.out.println("Supervisor acceptance passed; quote-snapshot");
    }
}
