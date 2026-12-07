import capabilities.AtlasMaterial;
import capabilities.KeflexLenses;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class AtlasClockLensesTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        byte[] bytes={1,2,3,4,5,6,7,8};
        var raw=KeflexLenses.evaluate(KeflexLenses.Lens.BYTES,bytes,0,16,"");
        check(Arrays.equals(AtlasMaterial.encode(raw,AtlasMaterial.Encoding.BYTE_VALUES),new byte[]{1,2,3,4,5,6,7,8,1,2,3,4,5,6,7,8}));
        var xy=new KeflexLenses.View(KeflexLenses.Kind.POINTS,new double[]{3,4},new double[]{1,2},0,new int[0],"");
        var b=ByteBuffer.wrap(AtlasMaterial.encode(xy,AtlasMaterial.Encoding.XY_FLOAT64_LE)).order(ByteOrder.LITTLE_ENDIAN);
        check(b.getDouble()==1&&b.getDouble()==3&&b.getDouble()==2&&b.getDouble()==4);
        var numeric=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(-1.25).array();
        var result=KeflexLenses.evaluate(KeflexLenses.Lens.FLOAT64,numeric,0,16,"");
        for(double x:result.y())check(x==-1.25);
        for(var lens:KeflexLenses.Lens.values()){
            var view=KeflexLenses.evaluate(lens,bytes,0,32,"wood water");
            for(double x:view.y())check(Double.isFinite(x));
        }
        System.out.println("AtlasClockLensesTest passed");
    }
}
