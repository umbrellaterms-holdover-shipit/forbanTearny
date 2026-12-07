package capabilities;
import java.util.*;
public final class SharedPcmTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args){
        byte[] bytes=new byte[6];Arrays.fill(bytes,(byte)99);
        for(int v=-32768;v<=32767;v++){
            Pcm16.write(bytes,2,v);
            check(bytes[0]==99&&bytes[1]==99&&bytes[4]==99&&bytes[5]==99,"write bounds");
            check(Pcm16.read(bytes,2)==v,"signed endian roundtrip");
            float sample=v/32768f;
            check(Pcm16.unit(bytes,2)==sample&&Pcm16.rounded(sample)==v&&Pcm16.nearestEven(sample)==v,"unit roundtrip");
            check(NativeAudio.pcm(sample)==v,"real audio quantizer");
        }
        Random r=new Random(176);
        for(int c=1;c<=32;c++){
            byte[] pcm=new byte[c*2+4];r.nextBytes(pcm);float sum=0;
            for(int i=0;i<c;i++)sum+=(short)((pcm[2+i*2]&255)|(pcm[3+i*2]<<8))/32768f;
            check(Float.floatToRawIntBits(Pcm16.mono(pcm,2,c))==Float.floatToRawIntBits(sum/c),"channel mix");
        }
        for(float x:new float[]{-2,-1,-.5f/32768,0,.5f/32768,1.5f/32768,1,2,Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}){
            check(Pcm16.rounded(x)==(int)Math.max(-32768,Math.min(32767,Math.round(x*32768.0))),"round ties");
            check(Pcm16.nearestEven(x)==(int)Math.max(-32768,Math.min(32767,Math.rint(x*32768.0))),"even ties");
            check(Pcm16.symmetric(x)==(int)Math.round(Math.max(-1,Math.min(1,(double)x))*32767),"symmetric");
        }
        check(Pcm16.rounded(.5f/32768)==1&&Pcm16.nearestEven(.5f/32768)==0,"intentional quantizer difference");
        check(Pcm16.symmetric(-1)==-32767&&Pcm16.rounded(-1)==-32768,"intentional endpoint difference");
        System.out.println("SharedPcmTest passed");
    }
}
