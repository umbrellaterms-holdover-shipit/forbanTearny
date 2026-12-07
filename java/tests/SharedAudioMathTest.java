package capabilities;
import java.util.*;
public final class SharedAudioMathTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void same(double a,double b,String why){check(Double.doubleToRawLongBits(a)==Double.doubleToRawLongBits(b),why);}
    public static void main(String[] args){
        Random rng=new Random(13);
        for(int n:new int[]{1,2,7,48,256})for(int frames:new int[]{1,2,3,19,256,441}){
            float[] in=new float[n];for(int i=0;i<n;i++)in[i]=rng.nextFloat()*2-1;
            float[] expected=new float[frames];
            for(int i=0;i<frames;i++){
                double p=(double)i*(n-1)/Math.max(1,frames-1);int a=(int)p,b=Math.min(a+1,n-1);
                expected[i]=(float)(in[a]*(1-(p-a))+in[b]*(p-a));
            }
            check(Arrays.equals(expected,AudioMath.fitEndpoints(in,frames)),"endpoint fit");
            if(n==frames)check(AudioMath.fitEndpoints(in,frames)==in,"no-copy identity");
        }
        for(int i=0;i<=2000;i++){
            double pan=i/1000.-1,gain=rng.nextDouble(),pn=(pan+1)/2;
            same(AudioMath.powerLeft(gain,pan),gain*Math.sqrt((1-pan)/2),"sqrt left");
            same(AudioMath.powerRight(gain,pan),gain*Math.sqrt((1+pan)/2),"sqrt right");
            same(AudioMath.angleLeft(gain,pan),gain*Math.cos(pn*Math.PI/2),"angle left");
            same(AudioMath.angleRight(gain,pan),gain*Math.sin(pn*Math.PI/2),"angle right");
            for(int len:new int[]{0,1,17,480}){
                double start=rng.nextDouble(),target=rng.nextDouble();int at=i%501-1;
                same(AudioMath.rampAfter(start,target,len,at),len==0?target:start+(target-start)*Math.min(1,(at+1)/(double)len),"sample ramp");
            }
        }
        System.out.println("SharedAudioMathTest passed");
    }
}
