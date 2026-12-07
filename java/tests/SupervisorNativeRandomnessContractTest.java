package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeRandomnessContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var n=new NativeRandomness();var summary=(Map<?,?>)n.compare(64,8,7,0,"").get("standard");
        var values=(List<?>)summary.get("values");var lags=(List<?>)summary.get("lag_correlations");
        check(lags!=null&&lags.size()==16,"Missing lag profile");
        for(int lag=1;lag<=16;lag++){int count=values.size()-lag;double a=0,b=0;
        for(int i=0;i<count;i++){a+=((Number)values.get(i)).doubleValue()/count;b+=((Number)values.get(i+lag)).doubleValue()/count;}
        double aa=0,bb=0,ab=0;for(int i=0;i<count;i++){double x=((Number)values.get(i)).doubleValue()-a,y=((Number)values.get(i+lag)).doubleValue()-b;aa+=x*x;bb+=y*y;ab+=x*y;}
        near(((Number)lags.get(lag-1)).doubleValue(),ab/Math.sqrt(aa*bb));}
        near(((Number)lags.get(0)).doubleValue(),((Number)summary.get("lag1")).doubleValue());
        expect(IllegalArgumentException.class,()->n.compare(4097,8,0,0,""));expect(IllegalArgumentException.class,()->n.compare(64,0,0,0,""));
        System.out.println("Supervisor acceptance passed; randomness-lags");
    }
}
