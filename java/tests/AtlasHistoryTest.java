import capabilities.AtlasHistory;
import capabilities.KeflexLenses;
import java.util.Arrays;

public final class AtlasHistoryTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static KeflexLenses.View line(double... a){return new KeflexLenses.View(KeflexLenses.Kind.LINE,a,new double[0],0,new int[0],"");}
    public static void main(String[] args){
        var h=new AtlasHistory();h.limit(3);var a=line(2,4);h.capture(a);h.capture(a);check(h.size()==1);
        a.y()[0]=9;var b=line(4,8);h.capture(b);check(h.size()==2);
        check(Arrays.equals(h.output(b,AtlasHistory.Mode.MEAN).y(),new double[]{3,6}));
        check(Arrays.equals(h.output(b,AtlasHistory.Mode.CHANGE).y(),new double[]{2,4}));
        check(Arrays.equals(h.output(b,AtlasHistory.Mode.CENTERS).y(),new double[]{3,6}));
        check(Arrays.equals(h.output(b,AtlasHistory.Mode.WATERFALL).y(),new double[]{2,4,4,8}));
        check(Arrays.equals(h.output(b,AtlasHistory.Mode.RANGE).y(),new double[]{2,4}));
        h.capture(line(6,12));h.capture(line(8,16));check(h.size()==3);
        h.capture(line(1));check(h.size()==1);
        var large=line(new double[8192]);h.capture(large);double[] other=new double[8192];other[0]=1;h.capture(line(other));
        var waterfall=h.output(line(other),AtlasHistory.Mode.WATERFALL);check(waterfall.y().length==8192&&waterfall.columns()==8192&&waterfall.y()[0]==1);
        System.out.println("AtlasHistoryTest passed");
    }
}
