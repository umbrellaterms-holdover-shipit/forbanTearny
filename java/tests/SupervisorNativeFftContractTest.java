package tests;
import capabilities.*;
import java.util.*;
import java.nio.file.*;

/** Supervisor-owned behavior contract. */
public final class SupervisorNativeFftContractTest {
    interface Action {void run() throws Exception;}
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Double.isFinite(a)&&Math.abs(a-b)<1e-8,"Expected "+b+", got "+a);}
    static void expect(Class<? extends Throwable> type,Action a)throws Exception{try{a.run();}catch(Throwable e){if(type.isInstance(e))return;throw new AssertionError("Wrong failure",e);}throw new AssertionError("Expected "+type.getSimpleName());}
    static void cleanup(Path root)throws Exception{try(var s=Files.walk(root)){for(Path p:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    public static void main(String[] args)throws Exception{
        var m=NativeFft.class.getMethod("convolve",double[].class,double[].class);
        double[] a={1,2,3},b={4,-1};
        double[] result=(double[])m.invoke(null,a,b);
        check(result.length==4,"Linear convolution length");double[] expected={4,7,10,-3};
        for(int i=0;i<4;i++)near(result[i],expected[i]);
        check(Arrays.equals(a,new double[]{1,2,3})&&Arrays.equals(b,new double[]{4,-1}),"Changed inputs");
        check(((double[])m.invoke(null,new double[0],b)).length==0,"Empty convolution");
        double[] x=new double[513],y=new double[127];Random rng=new Random(7);
        for(int i=0;i<x.length;i++)x[i]=rng.nextDouble()-.5;for(int i=0;i<y.length;i++)y[i]=rng.nextDouble()-.5;
        double[] z=(double[])m.invoke(null,x,y);check(z.length==x.length+y.length-1,"Arbitrary length");
        for(int k=0;k<z.length;k++){double sum=0;for(int i=0;i<x.length;i++)if(k-i>=0&&k-i<y.length)sum+=x[i]*y[k-i];near(z[k],sum);}
        System.out.println("Supervisor acceptance passed; fft-convolution");
    }
}
