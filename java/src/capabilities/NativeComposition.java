package capabilities;
import java.util.*;
import java.nio.file.Path;

public final class NativeComposition implements AutoCloseable {
    private NativeSignal.Named a,b;
    private NativeAudio.Clip result;
    private final NativeAudio output=new NativeAudio();
    private double overlap;
    public NativeComposition(){sample();}
    public void sample(){a=NativeSignal.fixture("tone");b=NativeSignal.fixture("chirp");clear();}
    private void clear(){result=null;overlap=0;}
    public void capture(String role,NativeAudio.Clip clip,String name){
        var value=new NativeSignal.Named(clip,name);
        if(role.equals("a"))a=value;else if(role.equals("b"))b=value;else throw new IllegalArgumentException("Choose A or B");
        clear();
    }
    public void load(String role,Path path)throws Exception{capture(role,NativeAudio.read(path),path.getFileName().toString());}
    public static NativeAudio.Clip crossfade(NativeAudio.Clip a,NativeAudio.Clip b,double ms){
        if(a.rate()!=b.rate()||a.channels()!=b.channels())throw new IllegalArgumentException("Rates and channel counts must match");
        if(!Double.isFinite(ms)||ms<0||ms>5000)throw new IllegalArgumentException("Overlap must be 0–5000 ms");
        int c=a.channels(),n=Math.min(Math.min(a.frames(),b.frames()),(int)Math.rint(ms*a.rate()/1000));
        int frames=a.frames()+b.frames()-n;
        if(frames>Math.min(NativeAudio.MAX_FRAMES,30L*a.rate()))throw new IllegalArgumentException("Result exceeds native clip limit (30 s / 2M frames)");
        float[] out=new float[frames*c];
        int prefix=a.frames()-n;System.arraycopy(a.samples(),0,out,0,prefix*c);
        for(int i=0;i<n;i++){
            double angle=n==1?Math.PI/4:(Math.PI/2)*i/(n-1),x=Math.cos(angle),y=Math.sin(angle);
            for(int ch=0;ch<c;ch++)out[(prefix+i)*c+ch]=(float)(a.samples()[(prefix+i)*c+ch]*x+b.samples()[i*c+ch]*y);
        }
        System.arraycopy(b.samples(),n*c,out,a.frames()*c,(b.frames()-n)*c);
        return new NativeAudio.Clip(out,a.rate(),c);
    }
    public void join(double ms,String conversion){
        NativeAudio.Clip x=a.clip(),y=b.clip();
        if(conversion.equals("mono")){x=NativeAudio.transform(x,1,true,x.rate());y=NativeAudio.transform(y,1,true,x.rate());}
        else if(!conversion.equals("strict"))throw new IllegalArgumentException("Choose strict or mono");
        NativeAudio.Clip clip=crossfade(x,y,ms);result=clip;overlap=1000.0*(x.frames()+y.frames()-clip.frames())/clip.rate();output.install(clip,"Crossfade");
    }
    private static Map<String,Object> view(NativeAudio.Clip clip,String name){return Map.of("name",name,"audio",NativeAudio.metrics(clip,0,null));}
    public Map<String,Object> info(){
        Map<String,Object> out=new LinkedHashMap<>();out.put("a",view(a.clip(),a.name()));out.put("b",view(b.clip(),b.name()));out.put("overlap_ms",overlap);
        if(result!=null)out.put("result",view(result,"Crossfade"));return out;
    }
    public double audition()throws Exception{if(result==null)throw new IllegalStateException("Join clips first");return output.play("default",.12,0);}
    public String save(Path path)throws Exception{if(result==null)throw new IllegalStateException("Join clips first");return output.save(path);}
    public void stop(){output.stopPlayback();}
    public void close(){output.close();}
}
