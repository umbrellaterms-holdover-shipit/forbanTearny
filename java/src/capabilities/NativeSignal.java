package capabilities;
import java.util.*;
import java.nio.file.Path;

public final class NativeSignal {
    public record Named(NativeAudio.Clip clip,String name){}
    public record Pitch(Double hz,double confidence){}
    private Named source=fixture("tone");
    public static Named fixture(String kind){
        int rate=22050;float[] a=new float[2*rate];
        for(int i=0;i<a.length;i++){double t=i/(double)rate;
            a[i]=(float)switch(kind){
                case "tone"->.35*Math.sin(2*Math.PI*220*t);
                case "chirp"->.35*Math.sin(2*Math.PI*(80*t+180*t*t));
                case "pulse"->Math.sin(2*Math.PI*2*t)>0?.35*Math.sin(2*Math.PI*220*t):0;
                case "silence"->0;
                default->throw new IllegalArgumentException("Unknown fixture");
            };
        }return new Named(new NativeAudio.Clip(a,rate,1),"Synthetic "+kind);
    }
    public void sample(String kind){source=fixture(kind);}
    public void load(Path path)throws Exception{source=new Named(NativeAudio.read(path),path.getFileName().toString());}
    public void capture(NativeAudio.Clip clip){source=new Named(clip,"Microphone capture");}
    public Map<String,Object> analyze(String op,Object[] args){return analyze(source,op,args);}
    private static int integer(Object x){return ((Number)x).intValue();}
    private static double number(Object x){return ((Number)x).doubleValue();}
    private static String string(Object x){return String.valueOf(x);}
    private static double[] channel(NativeAudio.Clip clip,String ch,int begin,int length){
        if(!Set.of("mono","left","right").contains(ch)||ch.equals("right")&&clip.channels()==1)throw new IllegalArgumentException("Unavailable channel");
        int n=Math.max(0,Math.min(length,clip.frames()-begin));double[] a=new double[n];
        for(int i=0;i<n;i++){int p=(begin+i)*clip.channels();a[i]=clip.channels()==1?clip.samples()[p]:switch(ch){
            case "mono"->(clip.samples()[p]+(double)clip.samples()[p+1])*.5;
            case "right"->clip.samples()[p+1];default->clip.samples()[p];
        };}
        return a;
    }
    public static Map<String,Object> analyze(Named source,String op,Object[] args){
        NativeAudio.Clip clip=source.clip();int rate=clip.rate();
        double start=number(args[0]);int frames=integer(args[1]),begin=(int)Math.rint(start*rate);
        if(start<0||start>30||frames<16||frames>(op.equals("spectrum")?32768:8192))throw new IllegalArgumentException("Invalid window");
        String ch=string(args[op.equals("centroid")?6:2]);
        Map<String,Object> out=new LinkedHashMap<>();out.put("source",Map.of("name",source.name(),"rate",rate,"frames",clip.frames(),"seconds",clip.frames()/(double)rate));
        out.put("start",begin/(double)rate);
        if(op.equals("centroid")){
            int hop=integer(args[2]),count=integer(args[3]);String mass=string(args[4]);double inertia=number(args[5]);
            if(hop<1||hop>8192||count<1||count>256||inertia<0||inertia>10||!Set.of("absolute","energy","signed").contains(mass))throw new IllegalArgumentException("Invalid centroid settings");
            out.putAll(centroid(clip,ch,begin,frames,hop,count,mass,inertia));
        }else{
            double[] x=channel(clip,ch,begin,frames);if(x.length<16)throw new IllegalArgumentException("Choose at least 16 samples");
            if(op.equals("spectrum"))out.putAll(spectrum(x,rate,number(args[3])));
            else if(op.equals("wavelets"))out.putAll(wavelets(x,rate,number(args[3]),number(args[4])));
            else throw new IllegalArgumentException("Unknown analysis");
        }
        return out;
    }
    public static Pitch pitch(double[] samples,int rate){
        int n=samples.length,lo=Math.max(2,(int)Math.floor(rate/Math.min(1500.,rate/2.-1))),hi=Math.min((int)Math.ceil(rate/65.),n/2);
        if(hi<lo)return new Pitch(null,0);
        double mean=Arrays.stream(samples).average().orElse(0);
        int size=NativeFft.powerOfTwo(2*n-1);double[] re=new double[size],im=new double[size],energy=new double[n+1];
        for(int i=0;i<n;i++){re[i]=samples[i]-mean;energy[i+1]=energy[i]+re[i]*re[i];}
        if(Math.sqrt(energy[n]/n)<=.005)return new Pitch(null,0);
        NativeFft.transform(re,im,false);
        for(int i=0;i<size;i++){re[i]=re[i]*re[i]+im[i]*im[i];im[i]=0;}
        NativeFft.transform(re,im,true);
        for(int lag=0;lag<=hi+1;lag++){
            double den=Math.sqrt(Math.max(0,energy[n-lag]*(energy[n]-energy[lag])));
            re[lag]=den>0?re[lag]/den:0;
        }
        double best=0;for(int i=lo;i<=hi;i++)if(re[i]>=re[i-1]&&re[i]>re[i+1])best=Math.max(best,re[i]);
        best=Math.min(1,best);if(best<.75)return new Pitch(null,best);
        for(int lag=lo;lag<=hi;lag++)if(re[lag]>=re[lag-1]&&re[lag]>re[lag+1]&&re[lag]>=Math.max(.75,best*.92)){
            double a=re[lag-1],b=re[lag],c=re[lag+1],curve=a-2*b+c;
            double offset=curve==0?0:Math.max(-.5,Math.min(.5,.5*(a-c)/curve)),hz=rate/(lag+offset);
            return new Pitch(hz>=65&&hz<=1500?hz:null,Math.max(0,Math.min(1,b)));
        }return new Pitch(null,best);
    }
    public static Map<String,Object> spectrum(double[] x,int rate,double maxHz){
        if(maxHz<20)throw new IllegalArgumentException("Maximum frequency must be at least 20 Hz");
        int n=x.length;double[] r=new double[n],im=new double[n];double window=0,sq=0;
        for(int i=0;i<n;i++){double w=.5-.5*Math.cos(2*Math.PI*i/(n-1));window+=w;r[i]=x[i]*w;sq+=x[i]*x[i];}
        NativeFft.transform(r,im,false);
        int bins=n/2+1;double[] mag=new double[bins];int peak=1;
        for(int i=0;i<bins;i++){
            mag[i]=Math.hypot(r[i],im[i])*(i==0||n%2==0&&i==n/2?1:2)/window;
            if(i>0&&mag[i]>mag[peak])peak=i;
        }
        double ceiling=Math.min(maxHz,rate/2.),bin=rate/(double)n;
        int limit=Math.min(bins,(int)Math.floor(ceiling/bin)+1),groups=Math.min(512,limit);
        List<List<Double>> points=new ArrayList<>();
        for(int j=0;j<groups;j++){
            int a=j*limit/groups,b=(j+1)*limit/groups,k=a;
            for(int i=a+1;i<b;i++)if(mag[i]>mag[k])k=i;
            points.add(List.of(k*bin,20*Math.log10(Math.max(1e-6,mag[k]))));
        }
        Pitch p=pitch(x,rate);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("frames",n);out.put("max_hz",ceiling);out.put("bin_hz",bin);out.put("fft_peak_hz",mag[peak]>1e-6?peak*bin:null);
        out.put("pitch_hz",p.hz());out.put("periodicity",p.confidence());out.put("rms",Math.sqrt(sq/n));out.put("spectrum",points);return out;
    }
    /** Sampled complex Morlet convolution, zero-padded, 48 logarithmic scales. */
    public static Map<String,Object> wavelets(double[] x,int rate,double low,double high){
        high=Math.min(high,rate*.45);
        if(low<20||low>=high)throw new IllegalArgumentException("Frequency range must increase and stay below Nyquist");
        int n=x.length,m=NativeFft.powerOfTwo(2*n-1),columns=Math.min(128,n);
        double[] xr=Arrays.copyOf(x,m),xi=new double[m];NativeFft.transform(xr,xi,false);
        double[][] db=new double[48][columns];List<Double> hz=new ArrayList<>();double peak=-160;
        for(int i=0;i<48;i++){
            double f=low*Math.pow(high/low,i/47.),scale=rate/f;hz.add(f);
            int radius=Math.min(n-1,(int)Math.ceil(5*scale));double[] kr=new double[m],ki=new double[m];
            double norm=1/Math.sqrt(Math.PI*1.5*scale);
            for(int k=-radius;k<=radius;k++){
                double t=k/scale,weight=norm*Math.exp(-t*t/1.5),phase=2*Math.PI*t;
                int index=Math.floorMod(k,m);kr[index]=weight*Math.cos(phase);ki[index]=weight*Math.sin(phase);
            }
            NativeFft.transform(kr,ki,false);NativeFft.multiply(kr,ki,xr,xi);NativeFft.transform(kr,ki,true);
            for(int col=0;col<columns;col++){
                double v=0;for(int j=col*n/columns;j<(col+1)*n/columns;j++)v=Math.max(v,Math.hypot(kr[j],ki[j]));
                db[i][col]=20*Math.log10(Math.max(1e-8,v));peak=Math.max(peak,db[i][col]);
            }
        }
        List<List<Double>> rows=new ArrayList<>();
        for(double[] row:db){List<Double> r=new ArrayList<>();for(double value:row)r.add(Math.max(-60,value-peak));rows.add(r);}
        return Map.of("seconds",n/(double)rate,"frequencies",hz,"relative_db",rows,"peak_db",peak,"wavelet","Morlet 1.5 / 1.0 (native)");
    }
    private static Map<String,Object> centroid(NativeAudio.Clip clip,String ch,int begin,int n,int hop,int count,String mass,double inertia){
        double[] sin=new double[n],cos=new double[n];for(int i=0;i<n;i++){double a=2*Math.PI*i/n;sin[i]=Math.sin(a);cos[i]=Math.cos(a);}
        List<List<Double>> points=new ArrayList<>();double[] last=null;double px=0,py=0;
        for(int k=0;k<count;k++){
            int at=begin+k*hop;if(at+n>clip.frames())break;
            double[] a=channel(clip,ch,at,n);double total=0,x=0,y=0;
            for(int i=0;i<n;i++){
                double w=switch(mass){case "energy"->a[i]*a[i];case "signed"->a[i];default->Math.abs(a[i]);};
                total+=Math.abs(w);x+=w*sin[i];y-=w*cos[i];
            }
            if(total>1e-10){x/=total;y/=total;}else{x=y=0;}
            double norm=Math.hypot(x,y);if(norm>1){x/=norm;y/=norm;}
            if(k>0&&inertia>0){double alpha=-Math.expm1(-hop/(double)clip.rate()/inertia);x=px+alpha*(x-px);y=py+alpha*(y-py);}
            px=x;py=y;points.add(List.of(x,y));last=a;
        }
        if(last==null)throw new IllegalArgumentException("No complete window at that offset");
        List<Double> wave=new ArrayList<>();int bins=Math.min(256,n);
        for(int b=0;b<bins;b++){int a=b*n/bins,z=(b+1)*n/bins;double sum=0;for(int i=a;i<z;i++)sum+=last[i];wave.add(sum/(z-a));}
        return Map.of("points",points,"wave",wave,"frames",n,"hop",hop,"mass",mass,"count",points.size());
    }
}
