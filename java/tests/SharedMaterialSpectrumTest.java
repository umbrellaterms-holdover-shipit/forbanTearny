import java.awt.image.BufferedImage;
import java.util.*;

/** Original Maritime radix-2 implementation retained only as a regression oracle. */
public final class SharedMaterialSpectrumTest {
    static BufferedImage reference(byte[] pcm){
        final int N=256,W=160,H=96;
        var image=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        double[] real=new double[N],imag=new double[N],window=new double[N];
        for(int i=0;i<N;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/(N-1));
        int samples=pcm.length/2;
        for(int x=0;x<W;x++){
            int start=(int)((long)x*Math.max(0,samples-N)/(W-1));
            for(int i=0;i<N;i++){int p=2*(start+i);real[i]=p+1<pcm.length?(short)((pcm[p]&255)|(pcm[p+1]<<8))*window[i]/32768:0;imag[i]=0;}
            for(int i=1,j=0;i<N;i++){int bit=N>>1;for(; (j&bit)!=0;bit>>=1)j^=bit;j^=bit;if(i<j){double t=real[i];real[i]=real[j];real[j]=t;}}
            for(int len=2;len<=N;len*=2){double angle=-2*Math.PI/len;
                for(int k=0;k<N;k+=len)for(int j=0;j<len/2;j++){double c=Math.cos(angle*j),s=Math.sin(angle*j);int a=k+j,b=a+len/2;double r=real[b]*c-imag[b]*s,m=real[b]*s+imag[b]*c;real[b]=real[a]-r;imag[b]=imag[a]-m;real[a]+=r;imag[a]+=m;}}
            for(int y=0;y<H;y++){int bin=Math.min(N/2-1,1+(int)Math.round(Math.pow((H-1-y)/(double)(H-1),2)*126));
                double db=20*Math.log10(Math.max(1e-8,Math.hypot(real[bin],imag[bin])/(N/2)));
                double t=Math.max(0,Math.min(1,(db+75)/65));
                int r=(int)(11+220*t*t),gr=(int)(23+185*t),b=(int)(38+80*t+30*Math.sin(t*Math.PI));
                image.setRGB(x,y,(r<<16)|(gr<<8)|b);}
        }return image;
    }

    public static void main(String[] args){
        Random r=new Random(83);long pixels=0;int maxDiff=0;
        for(int n:new int[]{0,1,17,255,256,257,4096,8820}){
            byte[] pcm=new byte[n*2];r.nextBytes(pcm);
            for(int kind=0;kind<3;kind++){
                if(kind==1)for(int i=0;i<n;i++){int v=(int)(20000*Math.sin(i*2*Math.PI*440/22050));pcm[i*2]=(byte)v;pcm[i*2+1]=(byte)(v>>8);}
                if(kind==2)Arrays.fill(pcm,(byte)0);
                BufferedImage expected=reference(pcm),actual=MaterialSpectrum.render(pcm);
                if(expected.getWidth()!=actual.getWidth()||expected.getHeight()!=actual.getHeight())throw new AssertionError("Dimensions");
                for(int x=0;x<actual.getWidth();x++)for(int y=0;y<actual.getHeight();y++){
                    int a=expected.getRGB(x,y),b=actual.getRGB(x,y);pixels++;
                    for(int shift:new int[]{0,8,16}){
                        int diff=Math.abs(((a>>shift)&255)-((b>>shift)&255));maxDiff=Math.max(maxDiff,diff);
                        if(diff>1)throw new AssertionError("Spectrogram pixel delta "+diff);
                    }
                }
            }
        }
        System.out.println("SharedMaterialSpectrumTest passed: "+pixels+" pixels, max RGB component delta "+maxDiff);
    }
}
