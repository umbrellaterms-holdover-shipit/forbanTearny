import capabilities.AtlasMaterial;
import capabilities.KeflexLenses;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
public final class AtlasMaterialTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        var v=new KeflexLenses.View(KeflexLenses.Kind.LINE,new double[]{-2,0,2},new double[0],0,new int[0],"");
        byte[] bytes=AtlasMaterial.encode(v,AtlasMaterial.Encoding.FLOAT64_LE);
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);check(bytes.length==24&&b.getDouble()==-2&&b.getDouble()==0&&b.getDouble()==2);
        check(Arrays.equals(AtlasMaterial.encode(v,AtlasMaterial.Encoding.NORMALIZED_BYTES),new byte[]{0,(byte)128,(byte)255}));
        var c=new KeflexLenses.View(KeflexLenses.Kind.COLOR,new double[]{0x123456},new double[0],1,new int[0],"");
        check(Arrays.equals(AtlasMaterial.encode(c,AtlasMaterial.Encoding.RGB_BYTES),new byte[]{0x12,0x34,0x56}));
        try{AtlasMaterial.encode(v,AtlasMaterial.Encoding.RGB_BYTES);throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(Arrays.equals(v.y(),new double[]{-2,0,2}));System.out.println("AtlasMaterialTest passed");
    }
}
