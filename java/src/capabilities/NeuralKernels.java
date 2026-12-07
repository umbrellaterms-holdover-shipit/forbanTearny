package capabilities;

import java.util.Arrays;

/** Shared float32 neural kernels in tap/channel/unit order with bias last.
 * Callers own shape validation, weight budgets, activation, and learning.
 * Buffers must not alias inputs or weights. No allocation per output row. */
public final class NeuralKernels {
    private NeuralKernels(){}
    private static void accumulate(float[] input,int inputStart,int channels,
            float[] weights,int weightStart,int units,float[] output,int outputStart){
        for(int ch=0;ch<channels;ch++){
            float value=input[inputStart+ch];int kernel=weightStart+ch*units;
            for(int j=0;j<units;j++)output[outputStart+j]+=value*weights[kernel+j];
        }
    }
    private static void bias(float[] weights,int start,int units,float[] out,int dest){
        for(int j=0;j<units;j++)out[dest+j]+=weights[start+j];
    }
    /** Dense (one tap) or centered SAME Conv1D (three taps).
     * Missing edge taps are skipped, matching Ganglion's existing semantics. */
    public static void centered(float[] input,int rows,int channels,int units,int taps,
            float[] weights,int start,float[] out){
        int stride=channels*units;
        for(int row=0;row<rows;row++){
            int dest=row*units;Arrays.fill(out,dest,dest+units,0f);
            for(int tap=0;tap<taps;tap++){
                int source=taps==1?row:row+tap-1;
                if(source<0||source>=rows)continue;
                accumulate(input,source*channels,channels,weights,start+tap*stride,units,out,dest);
            }
            bias(weights,start+taps*stride,units,out,dest);
        }
    }
    /** Current sample followed by previous ticks in newest-first order.
     * History is caller-owned and advanced explicitly after activation. */
    public static void causal(float[] input,int channels,int units,int taps,
            float[] history,float[] weights,int start,float[] out){
        Arrays.fill(out,0f);
        int stride=channels*units;
        accumulate(input,0,channels,weights,start,units,out,0);
        for(int tap=1;tap<taps;tap++)
            accumulate(history,(tap-1)*channels,channels,weights,start+tap*stride,units,out,0);
        bias(weights,start+taps*stride,units,out,0);
    }
    public static void advanceHistory(float[] input,int channels,float[] history){
        if(history==null)return;
        System.arraycopy(history,0,history,channels,history.length-channels);
        System.arraycopy(input,0,history,0,channels);
    }
}
