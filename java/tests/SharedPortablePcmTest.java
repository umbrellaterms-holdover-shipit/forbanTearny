package chatterbox;
import java.util.*;
public final class SharedPortablePcmTest {
    static float[] reference(byte[] bytes,int channels,float rate){
        int n=bytes.length/(channels*2);float[] mono=new float[n];
        for(int i=0;i<n;i++){
            float total=0;for(int c=0;c<channels;c++){int k=(i*channels+c)*2;total+=(short)((bytes[k]&255)|(bytes[k+1]<<8))/32768f;}
            mono[i]=total/channels;
        }
        float[] out=new float[(int)Math.round(n*24000.0/rate)];
        for(int i=0;i<out.length;i++){double p=i*(double)rate/24000;int j=Math.min(n-1,(int)p),k=Math.min(n-1,j+1);out[i]=mono[j]+(mono[k]-mono[j])*(float)(p-j);}
        return out;
    }
    public static void main(String[] args)throws Exception{
        Random r=new Random(92);
        for(int c:new int[]{1,2,6,32})for(float rate:new float[]{8000,22050,24000,44100,48000,192000})for(int n:new int[]{0,1,17,511}){
            byte[] bytes=new byte[n*c*2+1];r.nextBytes(bytes);
            if(!Arrays.equals(reference(bytes,c,rate),PortablePcm.mono16(bytes,c,rate)))throw new AssertionError("Portable PCM parity");
        }
        System.out.println("SharedPortablePcmTest passed");
    }
}
