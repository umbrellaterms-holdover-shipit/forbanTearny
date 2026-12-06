package capabilities;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class NativeAudio implements AutoCloseable {
    public static final int MAX_FRAMES=2_000_000, MAX_BYTES=16*1024*1024;
    public record Clip(float[] samples,int rate,int channels){
        public Clip{
            if(rate<8000||rate>192000||channels<1||channels>2||samples.length%channels!=0
                ||samples.length/channels>Math.min(MAX_FRAMES,30L*rate))
                throw new IllegalArgumentException("Audio must be mono/stereo, 8–192 kHz, at most 30 s and 2 million frames");
        }
        public int frames(){return samples.length/channels;}
    }
    private Clip original,current;
    private String source;
    private volatile SourceDataLine playing;
    private volatile TargetDataLine recording;
    private volatile boolean closed, stopPlayback;
    public NativeAudio(){sample();}
    public void sample(){
        int rate=22050;float[] a=new float[rate*4];
        for(int i=0;i<rate*2;i++){
            double t=i/(double)rate,e=.3*Math.min(1,Math.min(t*20,(2-t)*20));
            a[2*i]=(float)(e*Math.sin(2*Math.PI*220*t));a[2*i+1]=(float)(e*Math.sin(2*Math.PI*330*t));
        }
        install(new Clip(a,rate,2),"Synthetic stereo / 220 + 330 Hz");
    }
    public void install(Clip clip,String name){original=current=clip;source=name;}
    public Clip current(){return current;}
    public static AudioFormat format(int rate,int channels){return new AudioFormat(rate,16,channels,true,false);}
    public static Clip decode(byte[] bytes,int rate,int channels){
        if(bytes.length%(2*channels)!=0)throw new IllegalArgumentException("Incomplete PCM frame");
        float[] a=new float[bytes.length/2];
        for(int i=0;i<a.length;i++)a[i]=(short)((bytes[2*i]&255)|(bytes[2*i+1]<<8))/32768f;
        return new Clip(a,rate,channels);
    }
    public static int pcm(float x){return (int)Math.max(-32768,Math.min(32767,Math.rint(x*32768.0)));}
    public static byte[] encode(Clip clip,int first,int frames,double volume){
        byte[] out=new byte[frames*clip.channels()*2];
        for(int i=0;i<frames*clip.channels();i++){
            float x=clip.samples()[first*clip.channels()+i];
            int v=pcm((float)(Math.max(-1,Math.min(1,x))*volume));
            out[2*i]=(byte)v;out[2*i+1]=(byte)(v>>8);
        }return out;
    }
    public static Clip read(Path path)throws Exception{
        long bytes=Files.size(path);if(bytes>MAX_BYTES)throw new IOException("WAV exceeds 16 MiB");
        if(!AudioSystem.getAudioFileFormat(path.toFile()).getType().equals(AudioFileFormat.Type.WAVE))throw new IOException("Choose a WAV file");
        try(AudioInputStream in=AudioSystem.getAudioInputStream(path.toFile())){
            AudioFormat f=in.getFormat();int rate=(int)f.getSampleRate(),c=f.getChannels();
            if(!f.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED)||f.getSampleSizeInBits()!=16||f.isBigEndian()
                ||c<1||c>2||rate<8000||rate>192000||f.getFrameSize()!=2*c)
                throw new IOException("Choose a mono/stereo little-endian PCM16 WAV");
            int limit=Math.min(MAX_FRAMES,rate*30)*c*2;
            byte[] data=in.readNBytes(limit+2*c);
            if(data.length>limit)throw new IOException("WAV exceeds duration/frame limit");
            return decode(data,rate,c);
        }
    }
    public void load(Path path)throws Exception{install(read(path),path.getFileName().toString());}
    public static Clip transform(Clip from,double gain,boolean mono,int rate){
        if(!Double.isFinite(gain)||gain<0||gain>4||rate<8000||rate>192000)throw new IllegalArgumentException("Invalid gain or rate");
        int c=mono?1:from.channels(), n=(int)Math.ceil(from.frames()*(double)rate/from.rate());
        if(n>Math.min(MAX_FRAMES,30L*rate))throw new IllegalArgumentException("Resampled clip exceeds frame limit");
        float[] result=new float[n*c];
        // Windowed sinc with antialiasing, bounded support; not SciPy polyphase exact.
        double ratio=from.rate()/(double)rate,cutoff=Math.min(1,rate/(double)from.rate());
        for(int i=0;i<n;i++){
            double t=i*ratio;int center=(int)t;
            for(int ch=0;ch<c;ch++){
                double sum=0,weight=0;
                if(rate==from.rate()){sum=value(from,i,ch,mono);weight=1;}
                else{
                    int radius=(int)Math.min(384,Math.ceil(16/cutoff));
                    for(int j=Math.max(0,center-radius+1);j<=Math.min(from.frames()-1,center+radius);j++){
                        double d=t-j;if(Math.abs(d)>=radius)continue;
                        double x=Math.PI*d*cutoff;
                        double w=cutoff*(Math.abs(x)<1e-12?1:Math.sin(x)/x)*(.5+.5*Math.cos(Math.PI*d/radius));
                        sum+=value(from,j,ch,mono)*w;weight+=w;
                    }
                }
                result[i*c+ch]=(float)(gain*(Math.abs(weight)>1e-12?sum/weight:0));
            }
        }
        return new Clip(result,rate,c);
    }
    private static double value(Clip c,int i,int ch,boolean mono){
        if(mono&&c.channels()==2)return (c.samples()[2*i]+c.samples()[2*i+1])*.5;
        return c.samples()[i*c.channels()+ch];
    }
    public void transform(double gain,String layout,String target){current=transform(original,gain,layout.equals("mono"),target.equals("original")?original.rate():Integer.parseInt(target));}
    public static Map<String,Object> metrics(Clip clip,double start,Double duration){
        int n=clip.frames(),c=clip.channels(),rate=clip.rate();
        int begin=Math.min(n,(int)Math.round(start*rate)),end=duration==null?n:Math.min(n,begin+Math.max(1,(int)Math.round(duration*rate)));
        List<Double> peak=new ArrayList<>(),rms=new ArrayList<>();List<Object> envelope=new ArrayList<>(),first=new ArrayList<>();
        long over=0;
        for(int ch=0;ch<c;ch++){
            double p=0,s=0;for(int i=0;i<n;i++){double v=clip.samples()[i*c+ch];p=Math.max(p,Math.abs(v));s+=v*v;if(v< -1||v>32767/32768.0)over++;}
            peak.add(p);rms.add(n==0?0:Math.sqrt(s/n));
            List<List<Double>> points=new ArrayList<>();int buckets=Math.min(256,end-begin);
            for(int b=0;b<buckets;b++){
                int a=begin+b*(end-begin)/buckets,z=begin+(b+1)*(end-begin)/buckets;double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
                for(int i=a;i<z;i++){double v=clip.samples()[i*c+ch];lo=Math.min(lo,v);hi=Math.max(hi,v);}
                points.add(List.of(lo,hi));
            }envelope.add(points);
        }
        for(int i=0;i<Math.min(12,n);i++){List<Integer> row=new ArrayList<>();for(int ch=0;ch<c;ch++)row.add(pcm(clip.samples()[i*c+ch]));first.add(row);}
        Map<String,Object> out=new LinkedHashMap<>();out.put("frames",n);out.put("rate",rate);out.put("channels",c);out.put("seconds",n/(double)rate);
        out.put("peak",peak);out.put("rms",rms);out.put("over_range_samples",over);out.put("preview_start",begin/(double)rate);out.put("preview_end",end/(double)rate);
        out.put("envelope",envelope);out.put("first_pcm16",first);return out;
    }
    public Map<String,Object> info(double start,Double duration){return view(original,current,source,start,duration);}
    public static Map<String,Object> view(Clip original,Clip current,String source,double start,Double duration){
        return Map.of("source",source,"original",metrics(original,start,duration),"current",metrics(current,start,duration));
    }
    public Map<String,Object> info(Object[] region){return info(((Number)region[0]).doubleValue(),region.length==1?null:((Number)region[1]).doubleValue());}
    public String save(Path path)throws Exception{
        if(!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wav"))throw new IOException("Choose a new .wav file");
        Clip c=current;byte[] data=encode(c,0,c.frames(),1);
        try(OutputStream out=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW);
            AudioInputStream stream=new AudioInputStream(new ByteArrayInputStream(data),format(c.rate(),c.channels()),c.frames())){
            AudioSystem.write(stream,AudioFileFormat.Type.WAVE,out);
        }return path.toString();
    }
    public static List<Map<String,Object>> devices(){
        List<Map<String,Object>> out=new ArrayList<>();Mixer.Info[] infos=AudioSystem.getMixerInfo();
        for(int i=0;i<infos.length;i++){
            Mixer m=AudioSystem.getMixer(infos[i]);
            boolean input=Arrays.stream(m.getTargetLineInfo()).anyMatch(l->TargetDataLine.class.isAssignableFrom(l.getLineClass()));
            boolean output=Arrays.stream(m.getSourceLineInfo()).anyMatch(l->SourceDataLine.class.isAssignableFrom(l.getLineClass()));
            if(input||output)out.add(Map.of("index",i,"name",infos[i].getName(),"inputs",input?1:0,"outputs",output?1:0));
        }return out;
    }
    private static Line getLine(Class<? extends DataLine> type,AudioFormat format,Object device)throws LineUnavailableException{
        DataLine.Info info=new DataLine.Info(type,format);
        if("default".equals(device))return AudioSystem.getLine(info);
        int i=((Number)device).intValue();Mixer.Info[] mixers=AudioSystem.getMixerInfo();
        if(i<0||i>=mixers.length)throw new IllegalArgumentException("Device disappeared; scan again");
        return AudioSystem.getMixer(mixers[i]).getLine(info);
    }
    public static TargetDataLine openInput(Object device,int rate,int channels)throws LineUnavailableException{
        AudioFormat f=format(rate,channels);TargetDataLine line=(TargetDataLine)getLine(TargetDataLine.class,f,device);
        try{line.open(f,Math.max(1024,rate*channels*2/5));line.start();return line;}
        catch(LineUnavailableException|RuntimeException e){line.close();throw e;}
    }
    public void record(double seconds,int rate,int channels,Object device)throws Exception{
        if(seconds<.1||seconds>10)throw new IllegalArgumentException("Record 0.1–10 seconds");
        TargetDataLine line=openInput(device,rate,channels);recording=line;
        try{
            if(closed)throw new IOException("Window closed");
            byte[] bytes=new byte[(int)Math.round(rate*seconds)*channels*2];int pos=0;
            while(pos<bytes.length&&!closed&&line.isOpen()){int n=line.read(bytes,pos,bytes.length-pos);if(n<=0)break;pos+=n;}
            if(pos==0||closed)throw new IOException("Recording stopped");
            install(decode(Arrays.copyOf(bytes,pos),rate,channels),"Device recording");
        }finally{line.close();recording=null;}
    }
    public double play(Object device,double volume,double start)throws Exception{
        Clip c=current;int first=Math.min(c.frames(),(int)Math.round(start*c.rate())),frames=Math.min(c.frames()-first,10*c.rate());
        if(frames==0)throw new IOException("No audio at this position");
        if(!Double.isFinite(volume)||volume<0||volume>1)throw new IllegalArgumentException("Invalid monitor volume");
        AudioFormat f=format(c.rate(),c.channels());SourceDataLine line=(SourceDataLine)getLine(SourceDataLine.class,f,device);
        stopPlayback=false;
        try{
            line.open(f);playing=line;if(closed||stopPlayback)return 0;line.start();
            byte[] bytes=encode(c,first,frames,volume);int pos=0;
            while(pos<bytes.length&&!closed&&!stopPlayback&&line.isOpen()){
                int n=line.write(bytes,pos,Math.min(bytes.length-pos,4096));if(n<=0)break;pos+=n;
            }
            if(!closed&&!stopPlayback&&line.isOpen())line.drain();
            return pos/(double)(2*c.channels()*c.rate());
        }finally{line.close();playing=null;}
    }
    public void stopPlayback(){stopPlayback=true;SourceDataLine line=playing;if(line!=null)line.close();}
    public void close(){closed=true;stopPlayback();TargetDataLine line=recording;if(line!=null)line.close();}
}
