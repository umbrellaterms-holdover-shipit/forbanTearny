package ganglion;

import capabilities.AudioMath;
import java.util.*;

/** Activity-aware normalization; no upward gain on a lone quiet input.
 * Weights transition in audio time and never depend on graph evaluation speed.
 * Input arrays are read-only, and only scalar weights survive between blocks. */
final class ActivityMixer {
    static final double SILENT_RMS=1e-5,FULL_RMS=1e-3;
    static final int ATTACK=SampleStream.RATE*30/1000,RELEASE=SampleStream.RATE*120/1000;
    private Map<String,Double> weights=new HashMap<>();
    private boolean initialized;
    static double activity(double rms){
        double x=Math.max(0,Math.min(1,(rms-SILENT_RMS)/(FULL_RMS-SILENT_RMS)));
        return x*x*(3-2*x);
    }
    record Ramp(double start,double target,int length){
        double at(int i){return AudioMath.rampAfter(start,target,length,i);}
    }
    Block begin(int frames){return new Block(frames);}
    final class Block{
        final float[] sum,denom;
        final Map<String,Double> next=new HashMap<>();
        final Map<String,Ramp> ramps=new HashMap<>();
        Block(int frames){sum=new float[frames];denom=new float[frames];}
        void add(String id,float[] audio){
            double target=0;
            if(audio!=null){
                if(audio.length!=sum.length)throw new IllegalArgumentException("Wrong mixer block length");
                double power=0;
                for(float x:audio){if(!Float.isFinite(x))throw new IllegalArgumentException("Nonfinite sonified output");power+=(double)x*x;}
                target=activity(Math.sqrt(power/Math.max(1,audio.length)));
            }
            // Duplicate connections intentionally count twice but share one transition.
            Ramp ramp=ramps.get(id);
            if(ramp==null){
                double start=initialized?weights.getOrDefault(id,0.0):target;
                int length=(int)Math.ceil(Math.abs(target-start)*(target>start?ATTACK:RELEASE));
                ramp=new Ramp(start,target,length);ramps.put(id,ramp);
                next.put(id,ramp.at(sum.length-1));
            }
            if(ramp.start()==0&&ramp.target()==0)return;
            if(ramp.length()==0){
                float weight=(float)ramp.target();
                for(int i=0;i<sum.length;i++){denom[i]+=weight;if(audio!=null)sum[i]+=audio[i]*weight;}
            }else{
                int moving=Math.min(sum.length,ramp.length());
                for(int i=0;i<moving;i++){float weight=(float)ramp.at(i);denom[i]+=weight;if(audio!=null)sum[i]+=audio[i]*weight;}
                float weight=(float)ramp.target();
                if(weight!=0)for(int i=moving;i<sum.length;i++){denom[i]+=weight;if(audio!=null)sum[i]+=audio[i]*weight;}
            }
        }
        float[] finish(){
            for(int i=0;i<sum.length;i++)sum[i]/=Math.max(1,denom[i]);
            weights=next;initialized=true;
            return sum;
        }
    }
}
