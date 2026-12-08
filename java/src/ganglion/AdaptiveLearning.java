package ganglion;

import java.util.*;

/** Local learning-resource allocation. Always probe again; never suspend inference. */
final class AdaptiveLearning {
    static final int REJECTIONS_PER_STEP=4,MAX_MULTIPLIER=16;
    record Stimulus(double rms,double mean){
        static Stimulus measure(float[] input){
            double power=0,sum=0;int count=Math.min(64,input.length);
            for(int i=0;i<count;i++){double x=input[(int)((long)i*input.length/count)];power+=x*x;sum+=x;}
            return new Stimulus(Math.sqrt(power/Math.max(1,count)),sum/Math.max(1,count));
        }
        boolean changed(Stimulus other){
            if(other==null)return false;
            double scale=Math.max(rms,other.rms);
            if(scale<1e-9)return false;
            return Math.min(rms,other.rms)*4<scale||Math.abs(mean-other.mean)>.75*scale;
        }
    }
    private Engine.Node config;
    private int[] shape;
    private Stimulus anchor,pending;
    private int rejected;
    private long next;
    volatile int multiplier=1;
    volatile long skipped;
    boolean same(Engine.Node n,int[] dims){
        return config!=null&&config.kind().equals(n.kind())&&config.units()==n.units()
            &&Objects.equals(config.input(),n.input())&&config.extraInputs().equals(n.extraInputs())&&Objects.equals(config.function(),n.function())
            &&config.activation().equals(n.activation())&&config.scalarFunction()==n.scalarFunction()
            &&config.learning().equals(n.learning())&&Arrays.equals(shape,dims);
    }
    boolean due(Engine.Node n,long tick,float[] input,int[] dims){
        if(!same(n,dims)){config=n;shape=dims.clone();wake();anchor=null;}
        pending=Stimulus.measure(input);
        if(multiplier>1&&pending.changed(anchor)){wake();anchor=pending;}
        if(tick<next){skipped++;return false;}
        return true;
    }
    void wake(){multiplier=1;rejected=0;next=0;}
    void completed(long tick,int base,boolean accepted){
        if(accepted)wake();
        else if(++rejected>=REJECTIONS_PER_STEP){
            multiplier=Math.min(MAX_MULTIPLIER,multiplier*2);rejected=0;
        }
        anchor=pending;
        next=tick+(long)base*multiplier;
    }
}
