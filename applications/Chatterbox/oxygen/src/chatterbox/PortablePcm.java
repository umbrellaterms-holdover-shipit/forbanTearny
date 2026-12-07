package chatterbox;

import java.io.IOException;

/** Platform-independent PCM conversion; acquisition and playback are host responsibilities. */
final class PortablePcm {
    static final int RATE=24000;
    private PortablePcm(){}
    static double gain(double distance){return 1/Math.max(1,distance);}
    static double pan(double dx,double dy){return dx/Math.max(3,Math.hypot(dx,dy));}
    static float[] mono16(byte[] bytes,int channels,float rate)throws IOException{
        if(channels<1||channels>32||!Float.isFinite(rate)||rate<=0)throw new IOException("Invalid PCM format");
        int n=bytes.length/(channels*2);
        if(n==0)return new float[0];
        long length=Math.round(n*(double)RATE/rate);
        if(length>Integer.MAX_VALUE)throw new IOException("WAV too long to decode");
        float[] mono=new float[n];
        for(int i=0;i<n;i++){
            float total=0;
            for(int c=0;c<channels;c++){
                int k=(i*channels+c)*2;
                total+=(short)((bytes[k]&255)|(bytes[k+1]<<8))/32768f;
            }
            mono[i]=total/channels;
        }
        float[] out=new float[(int)length];
        for(int i=0;i<out.length;i++){
            double p=i*(double)rate/RATE;
            int j=Math.min(n-1,(int)p),k=Math.min(n-1,j+1);
            out[i]=mono[j]+(mono[k]-mono[j])*(float)(p-j);
        }
        return out;
    }
}
