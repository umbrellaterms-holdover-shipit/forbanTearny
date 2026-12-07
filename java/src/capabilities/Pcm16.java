package capabilities;

/** Device-independent little-endian PCM16. Quantizer policies intentionally
 * differ at half steps and at the negative full-scale endpoint. */
public final class Pcm16 {
    private Pcm16(){}
    public static short read(byte[] bytes,int offset){return (short)((bytes[offset]&255)|(bytes[offset+1]<<8));}
    public static float unit(byte[] bytes,int offset){return read(bytes,offset)/32768f;}
    public static float mono(byte[] bytes,int offset,int channels){
        float sum=0;
        for(int c=0;c<channels;c++)sum+=unit(bytes,offset+c*2);
        return sum/channels;
    }
    public static void write(byte[] bytes,int offset,int sample){bytes[offset]=(byte)sample;bytes[offset+1]=(byte)(sample>>8);}
    public static int rounded(float sample){return (int)Math.max(-32768,Math.min(32767,Math.round(sample*32768.0)));}
    public static int nearestEven(float sample){return (int)Math.max(-32768,Math.min(32767,Math.rint(sample*32768.0)));}
    public static int symmetric(double sample){return (int)Math.round(Math.max(-1,Math.min(1,sample))*32767);}
}
