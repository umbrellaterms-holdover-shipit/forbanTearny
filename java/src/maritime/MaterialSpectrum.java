package maritime;

import capabilities.NativeFft;
import capabilities.Pcm16;
import java.awt.image.BufferedImage;

/** Maritime material palette and spectral bin mapping, independently testable. */
final class MaterialSpectrum {
    static BufferedImage render(byte[] pcm){
        final int N=256,W=160,H=96;
        var image=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        double[] real=new double[N],imag=new double[N],window=new double[N];
        for(int i=0;i<N;i++)window[i]=NativeFft.hann(i,N);
        int samples=pcm.length/2;
        for(int x=0;x<W;x++){
            int start=(int)((long)x*Math.max(0,samples-N)/(W-1));
            for(int i=0;i<N;i++){int p=2*(start+i);real[i]=p+1<pcm.length?Pcm16.read(pcm,p)*window[i]/32768:0;imag[i]=0;}
            NativeFft.transform(real,imag,false);
            for(int y=0;y<H;y++){int bin=Math.min(N/2-1,1+(int)Math.round(Math.pow((H-1-y)/(double)(H-1),2)*126));
                double db=20*Math.log10(Math.max(1e-8,Math.hypot(real[bin],imag[bin])/(N/2)));
                double t=Math.max(0,Math.min(1,(db+75)/65));
                int r=(int)(11+220*t*t),gr=(int)(23+185*t),b=(int)(38+80*t+30*Math.sin(t*Math.PI));
                image.setRGB(x,y,(r<<16)|(gr<<8)|b);}
        }return image;
    }
}
