package capabilities;

import java.util.ArrayList;
import java.util.Comparator;

/** Monophonic fundamental estimator: normalized autocorrelation, cumulative
 * mean normalized difference (YIN-style), and harmonic spectral agreement.
 * Confidence is a heuristic signal-quality score, not a probability.
 * No source state: caller may supply a recent prior to break close ties. */
public final class FundamentalEstimator {
    private FundamentalEstimator(){}
    public record Estimate(double hz,double quality,double periodicity,double agreement){}
    private record Peak(double hz,double weight){}
    private record Match(double agreement,double orderCost,double refined){}
    private record Candidate(double hz,double quality,double periodicity,double agreement,double score){}
    static final double MIN_HZ=40,MAX_HZ=2000;
    public static Estimate estimate(float[] pcm,double rate,double[] magnitude,double priorHz){
        return compute(pcm,rate,magnitude,priorHz,false);
    }
    /** Continuous analyzer: quality describes evidence rather than gating output.
     * With no periodic information, retain a reference (or 150 Hz at startup).
     * The caller always samples the actual current spectrum at this reference. */
    public static Estimate analyze(float[] pcm,double rate,double[] magnitude,double priorHz){
        return compute(pcm,rate,magnitude,priorHz,true);
    }
    private static Estimate compute(float[] pcm,double rate,double[] magnitude,double priorHz,boolean continuous){
        int n=pcm.length;
        if(n<2||!Double.isFinite(rate)||rate<=0||magnitude.length!=n/2+1)return null;
        double upper=Math.min(MAX_HZ,rate*.45),lower=Math.min(MIN_HZ,upper);
        double reference=clamp(Double.isFinite(priorHz)&&priorHz>0?priorHz:150,lower,upper);
        Estimate noEvidence=new Estimate(reference,0,0,0);
        if(n<64)return continuous?noEvidence:null;
        int lo=Math.max(2,(int)Math.floor(rate/Math.min(MAX_HZ,rate*.45)));
        int hi=Math.min(n/3,(int)Math.ceil(rate/MIN_HZ));
        if(hi<lo)return continuous?noEvidence:null;
        double mean=0;for(float x:pcm){if(!Float.isFinite(x))return null;mean+=x;}mean/=n;
        int size=NativeFft.powerOfTwo(2*n-1);
        double[] re=new double[size],im=new double[size],energy=new double[n+1];
        for(int i=0;i<n;i++){re[i]=pcm[i]-mean;energy[i+1]=energy[i]+re[i]*re[i];}
        if(Math.sqrt(energy[n]/n)<(continuous?1e-8:.0005))return continuous?noEvidence:null;
        NativeFft.transform(re,im,false);
        for(int i=0;i<size;i++){re[i]=re[i]*re[i]+im[i]*im[i];im[i]=0;}
        NativeFft.transform(re,im,true);
        double[] corr=new double[hi+2],yin=new double[hi+2];corr[0]=yin[0]=1;
        double cumulative=0;
        for(int lag=1;lag<=hi+1;lag++){
            double ea=energy[n-lag],eb=energy[n]-energy[lag],den=Math.sqrt(Math.max(0,ea*eb));
            corr[lag]=den>1e-20?clamp(re[lag]/den,-1,1):0;
            // Overlap-normalized difference avoids favoring long lags merely because fewer samples overlap.
            double diff=Math.max(0,ea+eb-2*re[lag])/(n-lag);
            cumulative+=diff;yin[lag]=cumulative>1e-20?diff*lag/cumulative:1;
        }
        var peaks=peaks(magnitude,rate/n);
        if(peaks.isEmpty())return continuous?noEvidence:null;
        Candidate best=null;
        for(int lag=lo;lag<=hi;lag++){
            boolean cp=corr[lag]>=corr[lag-1]&&corr[lag]>corr[lag+1];
            boolean yp=yin[lag]<=yin[lag-1]&&yin[lag]<yin[lag+1];
            if(!cp&&!yp)continue;
            if(continuous?corr[lag]<.08:(corr[lag]<.58||yin[lag]>.46))continue;
            double offset=cp?parabola(corr[lag-1],corr[lag],corr[lag+1]):parabola(yin[lag-1],yin[lag],yin[lag+1]);
            double hz=rate/(lag+offset);
            if(hz<MIN_HZ||hz>Math.min(MAX_HZ,rate*.45))continue;
            Match m=match(peaks,hz,rate/n);
            if(!continuous&&m.agreement<.53)continue;
            double periodicity=clamp(corr[lag],0,1),difference=1-clamp(yin[lag],0,1);
            double quality=.52*periodicity+.20*difference+.28*m.agreement;
            // Prefer a simple harmonic explanation when repeated multiples fit
            // equally well. Do not require energy at H1: H2/H3 can establish f0.
            double score=quality-.085*m.orderCost;
            if(Double.isFinite(priorHz)&&priorHz>0){
                double octaves=Math.abs(Math.log(hz/priorHz)/Math.log(2));
                score+=(continuous?.025:.010)*Math.exp(-Math.pow(octaves/.10,2));
            }
            // Spectral peak interpolation improves off-bin accuracy, but cannot
            // move the candidate far from its independently measured period.
            double refined=m.refined;
            if(Double.isFinite(refined)&&Math.abs(refined/hz-1)<.025)
                hz=.75*hz+.25*refined;
            Candidate candidate=new Candidate(hz,quality,periodicity,m.agreement,score);
            if(best==null||candidate.score>best.score+1e-9)best=candidate;
        }
        if(!continuous){
            if(best==null||best.quality<.67)return null;
            return new Estimate(best.hz,best.quality,best.periodicity,best.agreement);
        }
        // When local periodicity is poor, let real spectral peaks propose f0
        // candidates as well. Test their periods against the same waveform.
        // Keep this bounded: at most 8 peaks × 8 possible harmonic orders.
        if(best==null||best.quality<.67){
            Candidate ref=spectralCandidate(peaks,reference,rate/n,rate,corr,yin,lo,hi,priorHz);
            if(ref!=null&&(best==null||ref.score>best.score))best=ref;
            for(int i=0;i<Math.min(8,peaks.size());i++){
                for(int h=1;h<=8;h++){
                    double hz=peaks.get(i).hz/h;
                    if(hz<MIN_HZ||hz>upper)continue;
                    Candidate alt=spectralCandidate(peaks,hz,rate/n,rate,corr,yin,lo,hi,priorHz);
                    if(alt!=null&&(best==null||alt.score>best.score))best=alt;
                }
            }
            // Noise may still suggest a candidate, but don't jerk the reference
            // around when there is almost no temporal evidence.
            if(best==null||best.quality<.30){
                if(ref!=null)return new Estimate(reference,ref.quality,ref.periodicity,ref.agreement);
                return noEvidence;
            }
        }
        return new Estimate(best.hz,best.quality,best.periodicity,best.agreement);
    }
    static Candidate spectralCandidate(ArrayList<Peak> peaks,double hz,double bin,double rate,double[] corr,double[] yin,int lo,int hi,double prior){
        double lag=rate/hz;
        if(lag<lo||lag>hi)return null;
        int i=(int)Math.floor(lag);double f=lag-i;
        double periodicity=clamp(corr[i]*(1-f)+corr[i+1]*f,0,1);
        double difference=1-clamp(yin[i]*(1-f)+yin[i+1]*f,0,1);
        Match m=match(peaks,hz,bin);
        double quality=.52*periodicity+.20*difference+.28*m.agreement;
        double score=quality-.085*m.orderCost;
        if(Double.isFinite(prior)&&prior>0)score+=.025*Math.exp(-Math.pow(Math.log(hz/prior)/Math.log(2)/.10,2));
        return new Candidate(hz,quality,periodicity,m.agreement,score);
    }
    static double clamp(double x,double lo,double hi){return Math.max(lo,Math.min(hi,x));}
    static double parabola(double a,double b,double c){
        double d=a-2*b+c;
        return Math.abs(d)<1e-15?0:clamp(.5*(a-c)/d,-.5,.5);
    }
    static ArrayList<Peak> peaks(double[] m,double bin){
        double max=0;for(int i=1;i<m.length;i++)if(i*bin>=30&&i*bin<=12000)max=Math.max(max,m[i]);
        var result=new ArrayList<Peak>();
        if(max<=1e-10)return result;
        for(int i=1;i<m.length;i++){
            if(i*bin<30||i*bin>12000||m[i]<max*.035||m[i]<m[i-1]||(i+1<m.length&&m[i]<=m[i+1]))continue;
            double offset=i+1<m.length?parabola(Math.log(Math.max(1e-12,m[i-1])),Math.log(Math.max(1e-12,m[i])),Math.log(Math.max(1e-12,m[i+1]))):0;
            result.add(new Peak((i+offset)*bin,Math.pow(m[i]/max,.75)));
        }
        result.sort(Comparator.comparingDouble(Peak::weight).reversed());
        if(result.size()>16)result.subList(16,result.size()).clear();
        return result;
    }
    static Match match(ArrayList<Peak> peaks,double hz,double bin){
        double total=0,aligned=0,orderCost=0,refined=0,refinedWeight=0;
        for(Peak p:peaks){
            int h=(int)Math.round(p.hz/hz);
            total+=p.weight;
            if(h<1||h>64)continue;
            double tolerance=Math.min(hz*.22,Math.max(bin*.75,hz*.035));
            double error=Math.abs(p.hz-h*hz);
            double fit=Math.exp(-.5*Math.pow(error/tolerance,2));
            double w=p.weight*fit;
            aligned+=w;orderCost+=w*(1-1/Math.sqrt(h));
            if(error<=tolerance){refined+=w*p.hz/h;refinedWeight+=w;}
        }
        return new Match(aligned/total,aligned>0?orderCost/aligned:1,refinedWeight>0?refined/refinedWeight:Double.NaN);
    }
}
