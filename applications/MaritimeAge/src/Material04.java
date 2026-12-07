import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Names and actual tuning-fork spectra; no dependency or additional file scan. */
final class Material04 implements AutoCloseable {
    static final String[] EMOTIONS=("happy angry anxious calm cheerful curious solemn hopeful joyful tender melancholy jealous proud shy brave weary peaceful restless ecstatic lonely serene bitter startled amused grateful nervous playful eager wistful dreamy gloomy patient furious excited timid relieved content fond grumpy delighted worried surprised bored bashful moody radiant pensive gentle mournful").split(" ");
    static final String[] NAMES=("smith baker carpenter fletcher potter miller taylor cooper mason fisher cook hunter weaver farmer brewer wright shepherd archer turner clark walker porter reed stone wood bell green brown white black gray fox wolfe finch rose king knight lane hill brook ford west east frost snow lake ash field moore shaw grant hayes watts young price ward cross banks wells rivers accountant architect engineer doctor nurse teacher librarian sailor captain pilot physicist artist musician writer poet dancer designer programmer mechanic electrician plumber painter gardener florist surveyor scientist analyst astronomer geologist biologist chemist dentist pharmacist surgeon therapist tailor jeweler barber butcher merchant grocer cashier lawyer judge historian translator editor reporter photographer conductor composer sculptor actor director paramedic courier driver technician researcher cartographer shipwright locksmith beekeeper botanist welder roofer miner stonemason astronomer").split(" ");
    static String name(Genome g){
        long a=Long.parseUnsignedLong(g.hash.substring(0,16),16),b=Long.parseUnsignedLong(g.hash.substring(16,32),16);
        return EMOTIONS[(int)Long.remainderUnsigned(a,EMOTIONS.length)]+"-"+NAMES[(int)Long.remainderUnsigned(b,NAMES.length)];
    }
    final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"material-spectra");t.setDaemon(true);return t;});
    final LinkedHashMap<String,BufferedImage> cache=new LinkedHashMap<>(64,.75f,true);
    Future<BufferedImage> pending;String pendingHash;
    final Set<String> failed=new HashSet<>();
    BufferedImage image(Genome g,int millis){
        String key=g.hash+":"+millis;
        if(pending!=null&&pending.isDone()){
            try{cache.put(pendingHash,pending.get());while(cache.size()>128)cache.remove(cache.keySet().iterator().next());}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(ExecutionException e){failed.add(pendingHash);System.err.println("Spectrogram failed: "+e.getCause());}
            pending=null;pendingHash=null;
        }
        var image=cache.get(key);
        if(image==null&&pending==null&&!failed.contains(key)){pendingHash=key;pending=worker.submit(()->spectrum(g.sound(millis)));}
        return image;
    }
    static BufferedImage spectrum(byte[] pcm){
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
    public void close(){worker.shutdownNow();}
}
