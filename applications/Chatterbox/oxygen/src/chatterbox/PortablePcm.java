package chatterbox;

import capabilities.Pcm16;
import capabilities.AudioMath;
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
        for(int i=0;i<n;i++)mono[i]=Pcm16.mono(bytes,i*channels*2,channels);
        return AudioMath.linearRate(mono,(int)length,rate,RATE);
    }
}
