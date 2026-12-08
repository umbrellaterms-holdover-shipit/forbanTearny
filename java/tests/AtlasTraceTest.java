import capabilities.AtlasTrace;
public final class AtlasTraceTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        var t=new AtlasTrace();t.limit(2);
        double[] a={1,3};t.capture(new double[0],a);t.capture(new double[0],a);check(t.frames().size()==1);
        a[0]=2;check(t.frames().get(0).y()[0]==1);t.capture(new double[0],a);
        t.capture(new double[0],new double[]{9});check(t.frames().size()==2&&t.frames().get(0).y()[0]==2);
        t.limit(0);check(t.frames().isEmpty());
        check(AtlasTrace.center(new double[]{-Double.MAX_VALUE,Double.MAX_VALUE})==0);
        check(AtlasTrace.opacity(0,3,.5)==.25&&AtlasTrace.opacity(2,3,.5)==1);
        System.out.println("AtlasTraceTest passed");
    }
}
