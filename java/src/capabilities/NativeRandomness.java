package capabilities;
import java.nio.file.Path;
import java.io.IOException;
import java.util.*;

public final class NativeRandomness {
    private byte[] data=NativeKeflex.SAMPLE;
    private String source="built-in text";
    public Map<String,Object> info(){return Map.of("source",source,"bytes",data.length);}
    public Map<String,Object> load(Path path)throws IOException{data=NativeKeflex.readGenome(path);source=path.getFileName().toString();return info();}
    public Map<String,Object> sample(String kind){
        if(kind.equals("text"))data=NativeKeflex.SAMPLE;
        else{data=new byte[256];for(int i=0;i<256;i++)data[i]=(byte)switch(kind){case "zero"->0;case "ramp"->i;case "alternating"->i%2==0?0xaa:0x55;default->throw new IllegalArgumentException("Unknown sample");};}
        source="sample: "+kind;return info();
    }
    public Map<String,Object> compare(int count,int bins,int seed,int offset,String text){
        if(count<1||count>4096)throw new IllegalArgumentException("count must be 1–4096");
        if(bins<1||bins>128)throw new IllegalArgumentException("bins must be 1–128");
        NativeKeflex k=new NativeKeflex();k.install(data,source,offset);
        if(!text.isEmpty())k.ingest(text);
        Random standard=new Random(seed);
        double[] a=new double[count],b=new double[count];
        for(int i=0;i<count;i++){a[i]=k.random();b[i]=standard.nextDouble();}
        return Map.of("keflex",summarize(a,bins),"standard",summarize(b,bins));
    }
    private static Map<String,Object> summarize(double[] values,int bins){
        int[] hist=new int[bins];double mean=0,variance=0,ma=0,mb=0,aa=0,bb=0,ab=0;Set<Double> unique=new HashSet<>();
        int n=values.length;
        for(double v:values){mean+=v/n;hist[Math.min(bins-1,(int)(v*bins))]++;unique.add(v);}
        for(int i=0;i<n;i++){double v=values[i];variance+=(v-mean)*(v-mean)/n;if(i<n-1){ma+=v/(n-1);mb+=values[i+1]/(n-1);}}
        for(int i=0;i<n-1;i++){double x=values[i]-ma,y=values[i+1]-mb;aa+=x*x;bb+=y*y;ab+=x*y;}
        Map<String,Object> out=new HashMap<>();out.put("values",Arrays.stream(values).boxed().toList());out.put("histogram",Arrays.stream(hist).boxed().toList());
        out.put("mean",mean);out.put("stddev",Math.sqrt(variance));out.put("lag1",aa>0&&bb>0?ab/Math.sqrt(aa*bb):null);out.put("unique",unique.size());
        // lag_correlations: Pearson autocorrelation for lags 1..min(16, n-1)
        int maxLag=Math.min(16,n-1);
        List<Double> lagCorrs=new ArrayList<>();
        if(variance==0.0){
            lagCorrs=null;
        }else{
            for(int lag=1;lag<=maxLag;lag++){
                int m=n-lag;
                double sumX=0,sumY=0;
                for(int i=0;i<m;i++){sumX+=values[i];sumY+=values[i+lag];}
                double meanX=sumX/m,meanY=sumY/m;
                double sxx=0,syy=0,sxy=0;
                for(int i=0;i<m;i++){
                    double x=values[i]-meanX,y=values[i+lag]-meanY;
                    sxx+=x*x;syy+=y*y;sxy+=x*y;
                }
                Double corr=(sxx>0&&syy>0)?sxy/Math.sqrt(sxx*syy):null;
                lagCorrs.add(corr);
            }
        }
        out.put("lag_correlations",lagCorrs);
        return out;
    }
}
