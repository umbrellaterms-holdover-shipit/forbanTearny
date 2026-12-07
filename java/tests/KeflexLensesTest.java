import capabilities.KeflexLenses;
import java.util.Arrays;
public final class KeflexLensesTest {
    public static void main(String[] args){
        byte[] g={(byte)0x81,2,3,4,5,6,7,8};byte[] old=g.clone();
        for(var lens:KeflexLenses.Lens.values()){
            var a=KeflexLenses.evaluate(lens,g,1,32,"wood water sky");
            var b=KeflexLenses.evaluate(lens,g,1,32,"wood water sky");
            if(a.y().length==0||!Arrays.equals(a.y(),b.y())||!Arrays.equals(a.x(),b.x()))throw new AssertionError(lens);
            for(double x:a.y())if(!Double.isFinite(x))throw new AssertionError(lens+" nonfinite");
        }
        var bits=KeflexLenses.evaluate(KeflexLenses.Lens.BITS,g,0,16,"");
        if(bits.y()[0]!=1||bits.y()[1]!=0||bits.y()[7]!=1)throw new AssertionError("bit order");
        var le=KeflexLenses.evaluate(KeflexLenses.Lens.WORD_LE,g,0,16,"");
        if(le.y()[0]!=641)throw new AssertionError("little endian");
        var hist=KeflexLenses.evaluate(KeflexLenses.Lens.HISTOGRAM,g,0,32,"");
        if(Arrays.stream(hist.y()).sum()!=32||hist.y()[129]!=4)throw new AssertionError("histogram");
        if(!Arrays.equals(g,old))throw new AssertionError("source mutation");
        System.out.println("KeflexLensesTest passed");
    }
}
