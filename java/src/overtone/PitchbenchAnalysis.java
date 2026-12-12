package overtone;

import capabilities.NativeFft;

/** Pitchbench's Hamming-window dominant-bin and harmonic analysis, independent of Swing.
 * PCM is normalized; frequencies are Hz, amplitudes are relative full scale. */
final class PitchbenchAnalysis {
    static final int WINDOW=4096;
    enum Metric {
        PITCH("Pitch (FFT peak, Hz)"), RMS("RMS amplitude"), PEAK("Peak amplitude"),
        CENTROID("Spectral centroid (Hz)"), FLATNESS("Spectral flatness"),
        ZERO_CROSS("Zero crossings / s"), HARMONIC_RATIO("Harmonic magnitude fraction"),
        PITCH_STD("Pitch variability (Hz)"), RMS_STD("RMS variability"),
        H1("Harmonic 1"), H2("Harmonic 2"), H3("Harmonic 3"), H4("Harmonic 4"),
        H5("Harmonic 5"), H6("Harmonic 6"), H7("Harmonic 7"), H8("Harmonic 8"),
        TIME("Time (s)");
        final String label;
        Metric(String label){this.label=label;}
        @Override public String toString(){return label;}
    }
    record Frame(double time,double pitch,double rms,double peak,double centroid,double flatness,
                 double zeroCross,double harmonicRatio,double[] harmonics,double pitchStd,double rmsStd){
        Frame variability(double p,double a){return new Frame(time,pitch,rms,peak,centroid,flatness,zeroCross,harmonicRatio,harmonics,p,a);}
        double value(Metric m){return switch(m){
            case PITCH->pitch;case RMS->rms;case PEAK->peak;case CENTROID->centroid;
            case FLATNESS->flatness;case ZERO_CROSS->zeroCross;case HARMONIC_RATIO->harmonicRatio;
            case PITCH_STD->pitchStd;case RMS_STD->rmsStd;case TIME->time;
            default->harmonics[m.ordinal()-Metric.H1.ordinal()];
        };}
    }
    static Frame measure(float[] pcm,double rate,double time){
        int n=pcm.length;
        if(n<2||!Double.isFinite(rate)||rate<=0)throw new IllegalArgumentException("Invalid audio frame");
        double[] re=new double[n],im=new double[n];
        double sq=0,peak=0,window=0;int crossings=0;
        for(int i=0;i<n;i++){
            double v=pcm[i],h=.54-.46*Math.cos(2*Math.PI*i/(n-1));
            re[i]=v*h;window+=h;sq+=v*v;peak=Math.max(peak,Math.abs(v));
            if(i>0&&(pcm[i]>=0)!=(pcm[i-1]>=0))crossings++;
        }
        NativeFft.transform(re,im,false);
        double[] mag=new double[n/2+1],harmonics=new double[8];
        double total=0,weighted=0,logs=0;int dominant=1;
        for(int k=1;k<mag.length;k++){
            mag[k]=2*Math.hypot(re[k],im[k])/window;
            total+=mag[k];weighted+=mag[k]*k*rate/n;
            logs+=Math.log(Math.max(1e-12,mag[k]));
            if(mag[k]>mag[dominant])dominant=k;
        }
        double rms=Math.sqrt(sq/n);
        boolean tonalEnergy=mag[dominant]>1e-7;
        double harmonicSum=0;
        if(tonalEnergy)for(int i=0;i<8;i++){
            int k=dominant*(i+1);
            harmonics[i]=k<mag.length?mag[k]:0;
            harmonicSum+=harmonics[i];
        }
        return new Frame(time,tonalEnergy?dominant*rate/n:Double.NaN,rms,peak,
            total>1e-12?weighted/total:Double.NaN,total>1e-12?Math.min(1,Math.exp(logs/(mag.length-1))/(total/(mag.length-1))):Double.NaN,
            crossings*rate/n,total>1e-12?harmonicSum/total:0,harmonics,Double.NaN,Double.NaN);
    }
    static double variability(Iterable<Frame> frames,Metric m,Frame next){
        int n=0;double mean=0,s=0;
        for(Frame f:frames){double v=f.value(m);if(Double.isFinite(v)){n++;double d=v-mean;mean+=d/n;s+=d*(v-mean);}}
        double v=next.value(m);if(Double.isFinite(v)){n++;double d=v-mean;mean+=d/n;s+=d*(v-mean);}
        return n==0?Double.NaN:Math.sqrt(Math.max(0,s/n));
    }
}
