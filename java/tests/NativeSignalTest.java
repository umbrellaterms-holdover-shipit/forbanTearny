import capabilities.*;
import java.util.*;

public final class NativeSignalTest {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        for(int n:new int[]{16,31,64,97}){
            double[] x=new double[n],r=new double[n],im=new double[n];
            for(int i=0;i<n;i++)x[i]=r[i]=Math.sin(i*.29)+.1*i;
            NativeFft.transform(r,im,false);
            for(int k=0;k<n;k++){
                double a=0,b=0;for(int i=0;i<n;i++){double t=-2*Math.PI*i*k/n;a+=x[i]*Math.cos(t);b+=x[i]*Math.sin(t);}
                check(Math.hypot(a-r[k],b-im[k])<1e-8,"FFT vs DFT");
            }
            NativeFft.transform(r,im,true);for(int i=0;i<n;i++)check(Math.abs(r[i]-x[i])<1e-9,"FFT inverse");
        }
        NativeSignal s=new NativeSignal();
        var result=s.analyze("spectrum",new Object[]{0.,8192,"mono",2000});
        check(Math.abs(((Number)result.get("pitch_hz")).doubleValue()-220)<1,"pitch");
        check(Math.abs(((Number)result.get("fft_peak_hz")).doubleValue()-220)<3,"FFT peak");
        var w=s.analyze("wavelets",new Object[]{0.,4096,"mono",40,1200});
        check(((List<?>)w.get("relative_db")).size()==48,"Morlet rows");
        var rows=(List<?>)w.get("relative_db");var frequencies=(List<?>)w.get("frequencies");
        int strongest=0;double best=-100;
        for(int i=0;i<rows.size();i++){double v=((Number)((List<?>)rows.get(i)).get(64)).doubleValue();if(v>best){best=v;strongest=i;}}
        check(Math.abs(((Number)frequencies.get(strongest)).doubleValue()-220)<35,"Morlet frequency");
        s.sample("silence");
        check(s.analyze("spectrum",new Object[]{0.,1024,"mono",2000}).get("pitch_hz")==null,"silence pitch");
        var c=s.analyze("centroid",new Object[]{0.,512,128,10,"absolute",0.,"mono"});
        for(Object p:(List<?>)c.get("points"))check(((List<?>)p).get(0).equals(0.0)&&((List<?>)p).get(1).equals(0.0),"silence center");
        var a=new NativeAudio.Clip(new float[]{1,1,1},8000,1);
        var b=new NativeAudio.Clip(new float[]{1,1,1},8000,1);
        var joined=NativeComposition.crossfade(a,b,.125);
        check(joined.frames()==5&&Math.abs(joined.samples()[2]-Math.sqrt(2))<1e-6,"equal power single frame");
        System.out.println("Native signal tests passed");
    }
}
