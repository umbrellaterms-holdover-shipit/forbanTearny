package overtone;

import capabilities.NativeFft;

/** Windowed spectral magnitude, encoded in 512 log-frequency bands.
 * One byte per band: 0 = below -90 dBFS, 255 = full scale or above.
 * Narrow bands interpolate FFT magnitudes; wider bands retain the peak. */
final class SpectrogramAnalysis {
    static final int WINDOW=4096,BANDS=512;
    static final double FLOOR_DB=-90;
    private SpectrogramAnalysis(){}
    static double minHz(double rate){return Math.min(20,rate/4);}
    static double frequency(double rate,double fraction){
        double min=minHz(rate);return min*Math.pow(rate/2/min,fraction);
    }
    static int intensity(double amplitude){
        if(!(amplitude>0))return 0;
        double db=20*Math.log10(amplitude);
        return (int)Math.round(255*Math.max(0,Math.min(1,(db-FLOOR_DB)/(-FLOOR_DB))));
    }
    static byte[] measure(float[] pcm,double rate){
        byte[] row=new byte[BANDS];
        if(pcm==null||pcm.length<2||!Double.isFinite(rate)||rate<=0)return row;
        int n=Math.min(pcm.length,WINDOW);
        double[] re=new double[WINDOW],im=new double[WINDOW];double sum=0;
        for(int i=0;i<n;i++){
            if(!Float.isFinite(pcm[i]))return row;
            double window=n<4?1:NativeFft.hann(i,n);
            re[i]=pcm[i]*window;sum+=window;
        }
        NativeFft.transform(re,im,false);
        double[] mag=new double[WINDOW/2+1];
        for(int i=0;i<mag.length;i++)mag[i]=Math.hypot(re[i],im[i])*(i==0||i==WINDOW/2?1:2)/sum;
        double bin=rate/WINDOW;
        for(int i=0;i<BANDS;i++){
            double lo=frequency(rate,i/(double)BANDS)/bin,hi=frequency(rate,(i+1.)/BANDS)/bin;
            double mid=Math.sqrt(lo*hi);int k=Math.min(mag.length-1,(int)Math.floor(mid));
            double peak=mag[k]+(mag[Math.min(k+1,mag.length-1)]-mag[k])*(mid-k);
            for(int j=Math.max(1,(int)Math.ceil(lo));j<mag.length&&j<=hi;j++)peak=Math.max(peak,mag[j]);
            row[i]=(byte)intensity(peak);
        }
        return row;
    }
}
