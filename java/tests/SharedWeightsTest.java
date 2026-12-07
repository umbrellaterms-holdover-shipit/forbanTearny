package capabilities;
import java.util.*;
public final class SharedWeightsTest {
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static int ix(int s,int c,int u,int t,int i,int j){return s+t*c*u+i*u+j;}
    static void same(float[] a,float[] b,String why){check(Arrays.equals(a,b),why);}
    public static void main(String[] args){
        Random random=new Random(801);
        for(int taps:new int[]{1,3})for(int oldIn=1;oldIn<=5;oldIn++)for(int newIn=1;newIn<=5;newIn++)
          for(int oldW=1;oldW<=4;oldW++)for(int newW=1;newW<=4;newW++){
            float[] old=new float[3+(oldIn*taps+1)*oldW+2],next=new float[5+(newIn*taps+1)*newW+1];
            for(int i=0;i<old.length;i++)old[i]=random.nextFloat()*2-1;
            Arrays.fill(next,17);float[] expected=next.clone(),saved=old.clone();
            for(int c=0;c<newIn;c++)for(int u=0;u<newW;u++){
                int from=c-1,unit=u<oldW?oldW-1-u:-1;
                float sign=c%2==0?-1:1;boolean zero=u%2==0;
                int count=NeuralWeights.inheritConnection(old,3,oldIn,oldW,from,unit,next,5,newIn,newW,c,u,taps,sign,zero);
                boolean matched=from>=0&&from<oldIn&&unit>=0;
                check(count==(matched?taps:0),"copy count");
                for(int t=0;t<taps;t++)if(unit>=0){
                    if(matched)expected[ix(5,newIn,newW,t,c,u)]=sign*old[ix(3,oldIn,oldW,t,from,unit)];
                    else if(zero)expected[ix(5,newIn,newW,t,c,u)]=0;
                }
                if(unit>=0){NeuralWeights.inheritBias(old,3,oldIn,oldW,unit,next,5,newIn,newW,u,taps);expected[ix(5,newIn,newW,taps,0,u)]=old[ix(3,oldIn,oldW,taps,0,unit)];}
            }
            same(expected,next,"remapped weights, retained initialization and offsets");same(old,saved,"champion unchanged");
        }
        float[] a=new float[30],b=new float[30];Arrays.fill(a,7);Arrays.fill(b,7);
        Random r1=new Random(91),r2=new Random(91);double limit=.187;
        NeuralWeights.initialize(a,3,24,limit,r1::nextDouble);
        for(int i=0;i<24;i++)b[3+i]=(float)((2*r2.nextDouble()-1)*limit);
        same(a,b,"seeded initialization and untouched bias");check(r1.nextDouble()==r2.nextDouble(),"draw count");
        float[] weights={2,3,Float.MAX_VALUE,4};float[] saved=weights.clone();
        check(!NeuralWeights.addFinite(weights,1,new float[]{2,Float.MAX_VALUE}),"overflow rejected");same(weights,saved,"atomic rejection");
        check(NeuralWeights.addFinite(weights,0,new float[]{-.5f,2}),"finite mutation");
        same(weights,new float[]{1.5f,5,Float.MAX_VALUE,4},"finite arithmetic");
        float[] bounded={7.9f,-7.9f,1,2},before=bounded.clone();double[] delta={.3,-.3,.123456789};
        NeuralWeights.addClamped(bounded,0,3,8,i->delta[i]);
        for(int i=0;i<3;i++)before[i]=(float)Math.max(-8,Math.min(8,before[i]+delta[i]));
        same(bounded,before,"clamped double arithmetic");
        System.out.println("SharedWeightsTest passed");
    }
}
