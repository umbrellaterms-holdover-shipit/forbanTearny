package overtone;

import java.util.Arrays;

/** Shared frame ceiling; incremental moments for large rolling analysis windows. */
final class AnalyzerHistory {
    static final int MAX_FRAMES=32_768;
    private AnalyzerHistory(){}
    static final class Variance {
        int n;
        double mean,m2;
        void clear(){n=0;mean=m2=0;}
        void add(double v){
            if(!Double.isFinite(v))return;
            double d=v-mean;mean+=d/++n;m2+=d*(v-mean);
        }
        void remove(double v){
            if(!Double.isFinite(v))return;
            if(n<=1){clear();return;}
            double d=v-mean;mean-=d/--n;m2=Math.max(0,m2-d*(v-mean));
        }
        double deviation(){return n==0?Double.NaN:Math.sqrt(Math.max(0,m2/n));}
    }

    /** Exact integer moments of bin occupancy at positions 1..n.
     * A vote at position i has weight i*i. On eviction all positions shift
     * by one, so the first two moments can be updated without replaying frames.
     * Smoothing is applied to the snapshot, not stored in the accumulator. */
    static final class Heat {
        private static final int H=PitchbenchAnalysis.RADIAL_HARMONICS,B=PitchbenchAnalysis.HEAT_BINS,ACTIVE=H*B;
        private final long[] count=new long[ACTIVE+1],first=new long[ACTIVE+1],second=new long[ACTIVE+1];
        private int n;
        void clear(){n=0;Arrays.fill(count,0);Arrays.fill(first,0);Arrays.fill(second,0);}
        private void vote(int k,int position,int sign){
            count[k]+=sign;first[k]+=(long)sign*position;second[k]+=(long)sign*position*position;
        }
        private void votes(PitchbenchAnalysis.Frame frame,int position,int sign){
            var radial=frame.radial();
            if(radial==null||!radial.signal())return;
            vote(ACTIVE,position,sign);
            for(int h=0;h<H;h++){
                double value=radial.harmonic(h);
                if(!Double.isFinite(value))continue;
                int b=(int)Math.round(Math.max(0,Math.min(1,value))*(B-1));
                vote(h*B+b,position,sign);
            }
        }
        void add(PitchbenchAnalysis.Frame frame){votes(frame,++n,1);}
        void remove(PitchbenchAnalysis.Frame oldest){
            if(n<=0)throw new IllegalStateException("Empty heat history");
            votes(oldest,1,-1);
            for(int i=0;i<count.length;i++){
                second[i]-=2*first[i]-count[i];
                first[i]-=count[i];
            }
            n--;
        }
        private double weight(){return (double)n*(n+1)*(2L*n+1)/6;}
        double activity(){return n==0?0:second[ACTIVE]/weight();}
        double[][] snapshot(){
            double[][] result=new double[H][B];
            if(n==0)return result;
            double total=weight();
            for(int h=0;h<H;h++)for(int b=0;b<B;b++){
                double v=0;
                for(int d=-2;d<=2;d++)if(b+d>=0&&b+d<B)
                    v+=second[h*B+b+d]*(3-Math.abs(d))/3.;
                result[h][b]=v/total;
            }
            return result;
        }
    }
}
