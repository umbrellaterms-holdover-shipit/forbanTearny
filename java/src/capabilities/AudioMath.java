package capabilities;

/** Device-independent interpolation and spatial gain arithmetic.
 * Caller owns clock, rounding, limits, buffers and transition policy. */
public final class AudioMath {
    private AudioMath(){}
    /** Weighted double interpolation; retain original order of operations. */
    public static double blend(float a,float b,double fraction){return a*(1-fraction)+b*fraction;}
    /** Endpoint-aligned sonification, not rate conversion. */
    public static float[] fitEndpoints(float[] in,int frames){
        if(in.length==frames)return in;
        float[] out=new float[frames];
        for(int i=0;i<frames;i++){
            double p=(double)i*(in.length-1)/Math.max(1,frames-1);
            int a=(int)p,b=Math.min(a+1,in.length-1);
            out[i]=(float)blend(in[a],in[b],p-a);
        }
        return out;
    }
    /** Rate-aligned linear interpolation with the historical float-slope
     * arithmetic (different from endpoint fit). Caller chooses output length. */
    public static float[] linearRate(float[] in,int frames,double sourceRate,double targetRate){
        float[] out=new float[frames];
        for(int i=0;i<frames;i++){
            double p=i*sourceRate/targetRate;
            int j=Math.min(in.length-1,(int)p),k=Math.min(in.length-1,j+1);
            out[i]=in[j]+(in[k]-in[j])*(float)(p-j);
        }
        return out;
    }
    /** Signed pan in [-1,1], no policy-dependent clamping. */
    public static double powerLeft(double gain,double pan){return gain*Math.sqrt((1-pan)/2);}
    public static double powerRight(double gain,double pan){return gain*Math.sqrt((1+pan)/2);}
    /** Trigonometric pan variant; preserve its distinct gain curve. */
    public static double angleLeft(double gain,double pan){return gain*Math.cos((pan+1.0)/2.0*Math.PI/2.0);}
    public static double angleRight(double gain,double pan){return gain*Math.sin((pan+1.0)/2.0*Math.PI/2.0);}
    /** Transition indexed by completed samples rather than wall time. */
    public static double rampAfter(double start,double target,int length,int sample){
        return length==0?target:start+(target-start)*Math.min(1,(sample+1)/(double)length);
    }
}
