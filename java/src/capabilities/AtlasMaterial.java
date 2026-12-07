package capabilities;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
public final class AtlasMaterial {
    private AtlasMaterial(){}
    public enum Encoding { FLOAT64_LE, NORMALIZED_BYTES, RGB_BYTES, XY_FLOAT64_LE, BYTE_VALUES }
    public static boolean supports(KeflexLenses.View view,Encoding encoding){
        if(view==null||encoding==null)return false;
        if(encoding==Encoding.RGB_BYTES)return view.kind()==KeflexLenses.Kind.COLOR;
        if(encoding==Encoding.XY_FLOAT64_LE)return view.x().length==view.y().length;
        if(encoding==Encoding.BYTE_VALUES){for(double v:view.y())if(v<0||v>255||v!=Math.rint(v))return false;}
        return true;
    }
    public static byte[] encode(KeflexLenses.View view,Encoding encoding){
        if(view==null||encoding==null)throw new IllegalArgumentException("Missing output");
        double[] y=view.y();if(y.length<1||y.length>8192)throw new IllegalArgumentException("Output size");
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(double v:y){if(!Double.isFinite(v))throw new IllegalArgumentException("Nonfinite output");lo=Math.min(lo,v);hi=Math.max(hi,v);}
        switch(encoding){
            case XY_FLOAT64_LE -> {if(view.x().length!=y.length)throw new IllegalArgumentException("No XY coordinates");ByteBuffer b=ByteBuffer.allocate(y.length*16).order(ByteOrder.LITTLE_ENDIAN);for(int i=0;i<y.length;i++){if(!Double.isFinite(view.x()[i]))throw new IllegalArgumentException("Nonfinite x");b.putDouble(view.x()[i]);b.putDouble(y[i]);}return b.array();}
            case BYTE_VALUES -> {if(!supports(view,encoding))throw new IllegalArgumentException("Not byte values");byte[] b=new byte[y.length];for(int i=0;i<y.length;i++)b[i]=(byte)(int)y[i];return b;}
            case FLOAT64_LE -> {ByteBuffer b=ByteBuffer.allocate(y.length*8).order(ByteOrder.LITTLE_ENDIAN);for(double v:y)b.putDouble(v);return b.array();}
            case NORMALIZED_BYTES -> {byte[] b=new byte[y.length];double range=hi/2-lo/2;for(int i=0;i<y.length;i++)b[i]=(byte)(range==0?0:Math.round(255*((y[i]/2-lo/2)/range)));return b;}
            case RGB_BYTES -> {if(view.kind()!=KeflexLenses.Kind.COLOR)throw new IllegalArgumentException("Not RGB");byte[] b=new byte[y.length*3];for(int i=0;i<y.length;i++){if(y[i]<0||y[i]>0xffffff||y[i]!=Math.rint(y[i]))throw new IllegalArgumentException("Invalid color");int c=(int)y[i];b[3*i]=(byte)(c>>>16);b[3*i+1]=(byte)(c>>>8);b[3*i+2]=(byte)c;}return b;}
        }throw new AssertionError();
    }
}
