package capabilities;

import java.util.*;

public final class SharedNeuralTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static float[] random(Random r,int size){float[] a=new float[size];for(int i=0;i<size;i++)a[i]=(r.nextFloat()-.5f)*8;return a;}
    static void same(float[] a,float[] b,String label){
        check(a.length==b.length,label+" length");
        for(int i=0;i<a.length;i++)check(Float.floatToRawIntBits(a[i])==Float.floatToRawIntBits(b[i]),label+" at "+i);
    }
    static float[] reference(float[] input,int rows,int channels,int units,int taps,float[] w,int start){
        float[] out=new float[rows*units];
        for(int row=0;row<rows;row++)for(int unit=0;unit<units;unit++){
            float sum=0;
            for(int tap=0;tap<taps;tap++){
                int source=taps==1?row:row+tap-1;if(source<0||source>=rows)continue;
                for(int ch=0;ch<channels;ch++)sum+=input[source*channels+ch]*w[start+(tap*channels+ch)*units+unit];
            }
            out[row*units+unit]=sum+w[start+taps*channels*units+unit];
        }
        return out;
    }
    static float[] causalReference(float[] now,float[] past,int channels,int units,int taps,float[] w,int start){
        float[] out=new float[units];
        for(int u=0;u<units;u++){
            float v=0;
            for(int t=0;t<taps;t++)for(int c=0;c<channels;c++)
                v+=(t==0?now[c]:past[(t-1)*channels+c])*w[start+(t*channels+c)*units+u];
            out[u]=v+w[start+taps*channels*units+u];
        }
        return out;
    }
    public static void main(String[] args){
        Random r=new Random(6231);
        for(int rows:new int[]{1,2,3,17,81})for(int c:new int[]{1,2,7,32})for(int u:new int[]{1,3,16})for(int taps:new int[]{1,3}){
            float[] in=random(r,rows*c),weights=random(r,5+(c*taps+1)*u+3),out=random(r,rows*u);
            float[] saved=in.clone(),originalWeights=weights.clone();
            NeuralKernels.centered(in,rows,c,u,taps,weights,5,out);
            same(out,reference(in,rows,c,u,taps,weights,5),"centered");
            same(in,saved,"input preserved");same(weights,originalWeights,"weights preserved");
            float[] history=taps==1?null:new float[c*(taps-1)];
            float[] previous=new float[c],older=new float[c],live=new float[u];
            for(int tick=0;tick<40;tick++){
                float[] next=random(r,c);
                float[] expected=causalReference(next,history,c,u,taps,weights,5);
                NeuralKernels.causal(next,c,u,taps,history,weights,5,live);
                same(expected,live,"causal");
                NeuralKernels.advanceHistory(next,c,history);
                if(history!=null){float[] h=new float[c*2];System.arraycopy(next,0,h,0,c);System.arraycopy(previous,0,h,c,c);same(h,history,"history");}
                older=previous;previous=next;
            }
        }
        float[] input={1,2,3},weights={1,2,3,4},center=new float[3],live=new float[1],history=new float[2];
        NeuralKernels.centered(input,3,1,1,3,weights,0,center);
        same(center,new float[]{12,18,12},"Ganglion centered fixture");
        float[] expected={5,8,14};
        for(int i=0;i<3;i++){
            float[] sample={input[i]};NeuralKernels.causal(sample,1,1,3,history,weights,0,live);
            same(live,new float[]{expected[i]},"causal fixture");NeuralKernels.advanceHistory(sample,1,history);
        }
        System.out.println("SharedNeuralTest passed");
    }
}
