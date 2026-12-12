package capabilities;

import java.util.Random;

/** Standalone deterministic fixtures; no device access. */
public final class FundamentalEstimatorTest {
    static final int RATE=48000,N=4096;
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static float[] signal(double hz,double[] harmonics,double noise,double dc){
        float[] a=new float[N];Random random=new Random(17);
        for(int i=0;i<N;i++){
            double phase=2*Math.PI*hz*i/RATE,x=dc;
            for(int h=0;h<harmonics.length;h++)x+=harmonics[h]*Math.sin((h+1)*phase+.27*h);
            a[i]=(float)(x+noise*(random.nextDouble()*2-1));
        }return a;
    }
    static double[] spectrum(float[] a){
        double[] re=new double[a.length],im=new double[a.length];double sum=0;
        for(int i=0;i<a.length;i++){double w=.54-.46*Math.cos(2*Math.PI*i/(a.length-1));re[i]=a[i]*w;sum+=w;}
        NativeFft.transform(re,im,false);
        double[] m=new double[a.length/2+1];
        for(int i=0;i<m.length;i++)m[i]=2*Math.hypot(re[i],im[i])/sum;
        return m;
    }
    static FundamentalEstimator.Estimate estimate(float[] a,double prior){return FundamentalEstimator.estimate(a,RATE,spectrum(a),prior);}
    static void near(float[] a,double expected,double prior,String name){
        var f=estimate(a,prior);
        check(f!=null&&Math.abs(f.hz()/expected-1)<.025,name+": "+f);
    }
    public static void main(String[] args){
        near(signal(223.7,new double[]{.6},0,0),223.7,Double.NaN,"off-bin sine");
        near(signal(173,new double[]{.08,.7,.14},0,0),173,Double.NaN,"dominant second harmonic");
        near(signal(197,new double[]{0,.6,.4},0,0),197,Double.NaN,"missing fundamental");
        near(signal(126,new double[]{0,0,.5,.4,.2},.02,0),126,Double.NaN,"missing first two harmonics");
        near(signal(92,new double[]{.5,.3,.1},.15,.1),92,Double.NaN,"noise and DC");
        near(signal(47,new double[]{.45,.2,.1},0,0),47,Double.NaN,"low voice");
        near(signal(1750,new double[]{.5,.15},0,0),1750,Double.NaN,"high note");
        near(signal(440,new double[]{.6},0,0),440,220,"actual octave change");
        near(signal(220,new double[]{.04,.6,.16},0,0),220,440,"prior must not force octave error");
        check(estimate(new float[N],Double.NaN)==null,"silence");
        check(estimate(signal(220,new double[0],.2,0),220)==null,"white noise with prior");
        check(estimate(signal(220,new double[0],0,.2),Double.NaN)==null,"DC");
        var silence=FundamentalEstimator.analyze(new float[N],RATE,new double[N/2+1],220);
        check(silence!=null&&silence.hz()==220&&silence.quality()==0,"continuous quiet reference");
        float[] noise=signal(220,new double[0],.2,0);
        var weak=FundamentalEstimator.analyze(noise,RATE,spectrum(noise),220);
        check(weak!=null&&Double.isFinite(weak.hz())&&weak.quality()<.55,"continuous noise estimate");
        float[] speech=signal(180,new double[]{.12,.2,.3,.16},.3,0);
        for(int i=0;i<speech.length;i++)speech[i]*=(float)(.3+.7*Math.sin(Math.PI*i/speech.length));
        var voiced=FundamentalEstimator.analyze(speech,RATE,spectrum(speech),180);
        check(voiced!=null&&Math.abs(voiced.hz()/180-1)<.10,"noisy voiced estimate "+voiced);
        System.out.println("Fundamental estimator fixtures passed");
    }
}
