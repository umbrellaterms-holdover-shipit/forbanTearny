package capabilities;

import java.util.function.DoubleSupplier;
import java.util.function.IntToDoubleFunction;

/** Shared tap/channel/unit weight operations. Callers retain their random
 * stream, scale, graph mapping and learning policy. */
public final class NeuralWeights {
    private NeuralWeights(){}
    public static void initialize(float[] weights,int start,int count,double limit,DoubleSupplier draw){
        for(int i=0;i<count;i++)weights[start+i]=(float)((2*draw.getAsDouble()-1)*limit);
    }
    public static int index(int start,int inputs,int width,int tap,int channel,int unit){
        return start+(tap*inputs+channel)*width+unit;
    }
    /** Copy one signed connection across all taps; preserve unmatched outputs.
     * Missing input is neutralized or retains initialization, as requested. */
    public static int inheritConnection(float[] from,int oldStart,int oldInputs,int oldWidth,int oldChannel,int oldUnit,
            float[] to,int newStart,int newInputs,int newWidth,int newChannel,int newUnit,int taps,float sign,boolean zeroMissing){
        if(oldUnit<0)return 0;
        boolean matched=oldChannel>=0&&oldChannel<oldInputs;
        for(int t=0;t<taps;t++){
            int dest=index(newStart,newInputs,newWidth,t,newChannel,newUnit);
            if(matched)to[dest]=sign*from[index(oldStart,oldInputs,oldWidth,t,oldChannel,oldUnit)];
            else if(zeroMissing)to[dest]=0;
        }
        return matched?taps:0;
    }
    public static void inheritBias(float[] from,int oldStart,int oldInputs,int oldWidth,int oldUnit,
            float[] to,int newStart,int newInputs,int newWidth,int newUnit,int taps){
        to[index(newStart,newInputs,newWidth,taps,0,newUnit)]=from[index(oldStart,oldInputs,oldWidth,taps,0,oldUnit)];
    }
    /** Float32 update, all-or-nothing if any candidate is nonfinite. */
    public static boolean addFinite(float[] weights,int start,float[] delta){
        for(int i=0;i<delta.length;i++)if(!Float.isFinite(weights[start+i]+delta[i]))return false;
        for(int i=0;i<delta.length;i++)weights[start+i]+=delta[i];
        return true;
    }
    /** Genefall's bounded double perturbation, rounded only after clipping. */
    public static void addClamped(float[] weights,int start,int count,double bound,IntToDoubleFunction delta){
        for(int i=0;i<count;i++)weights[start+i]=(float)Math.max(-bound,Math.min(bound,weights[start+i]+delta.applyAsDouble(i)));
    }
}
