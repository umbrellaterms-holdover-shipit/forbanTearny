package capabilities;

import javax.sound.sampled.*;
import java.nio.file.Path;
import java.util.*;

public final class NativeTones {
    public static final int RATE=44100, BLOCK=1024;
    private static final double TAU=2*Math.PI;
    private NativeTones(){}
    private static double bounded(double v,double low,double high,String name){
        if(!Double.isFinite(v)||v<low||v>high)throw new IllegalArgumentException("Invalid "+name+": expected "+low+"–"+high);
        return v;
    }
    private static NativeAudio.Clip clip(float[] data){return new NativeAudio.Clip(data,RATE,2);}
    private static double phase(double p){return p%TAU;}
    public record Target(double frequency,double pan,double amplitude){
        public Target{
            bounded(frequency,20,12000,"frequency");bounded(pan,0,1,"pan");bounded(amplitude,0,1,"amplitude");
        }
    }
    public record Voice(Target target,double phase){}
    public record Block(NativeAudio.Clip audio,Map<String,Voice> next){}
    public static Map<String,Target> targets(List<Object> rows){
        if(rows.size()>12)throw new IllegalArgumentException("Maximum 12 voices");
        Map<String,Target> out=new LinkedHashMap<>();
        for(Object value:rows){
            if(!(value instanceof List<?> row)||row.size()!=4)throw new IllegalArgumentException("Expected four voice fields");
            String id=String.valueOf(row.get(0));
            if(!id.matches("[A-Za-z0-9_-]{1,24}")||out.containsKey(id))throw new IllegalArgumentException("Invalid or duplicate voice ID: "+id);
            out.put(id,new Target(((Number)row.get(1)).doubleValue(),((Number)row.get(2)).doubleValue(),((Number)row.get(3)).doubleValue()));
        }
        return Collections.unmodifiableMap(out);
    }
    public static Block mix(int frames,Map<String,Target> targets,Map<String,Voice> previous){
        if(frames<1||frames>10*RATE)throw new IllegalArgumentException("Invalid mix block length");
        double[] output=new double[frames*2];
        Map<String,Voice> next=new LinkedHashMap<>();
        Set<String> keys=new LinkedHashSet<>(previous.keySet());keys.addAll(targets.keySet());
        for(String id:keys){
            Voice old=previous.get(id);Target target=targets.get(id);
            if(target==null)target=new Target(old.target().frequency(),old.target().pan(),0);
            Target prior=old==null?new Target(target.frequency(),target.pan(),0):old.target();
            double start=old==null?0:old.phase(),step=TAU*target.frequency()/RATE;
            for(int i=0;i<frames;i++){
                double t=frames==1?1:i/(double)(frames-1),amp=prior.amplitude()+t*(target.amplitude()-prior.amplitude());
                double angle=(prior.pan()+t*(target.pan()-prior.pan()))*Math.PI/2;
                double sample=Math.sin(start+i*step)*amp;
                output[2*i]+=sample*Math.cos(angle);output[2*i+1]+=sample*Math.sin(angle);
            }
            if(targets.containsKey(id))next.put(id,new Voice(target,phase(start+frames*step)));
        }
        float[] data=new float[output.length];for(int i=0;i<data.length;i++)data[i]=(float)output[i];
        return new Block(clip(data),Collections.unmodifiableMap(next));
    }
    private static NativeAudio.Clip faded(NativeAudio.Clip audio){
        float[] a=audio.samples().clone();int frames=audio.frames(),n=Math.min(frames/2,(int)Math.round(.012*audio.rate()));
        for(int i=0;i<n;i++){
            double ramp=n==1?0:i/(double)(n-1);
            for(int c=0;c<audio.channels();c++){
                int first=i*audio.channels()+c,last=(frames-1-i)*audio.channels()+c;
                a[first]=(float)(Math.max(-1,Math.min(1,a[first]))*ramp);
                a[last]=(float)(Math.max(-1,Math.min(1,a[last]))*ramp);
            }
        }
        return new NativeAudio.Clip(a,audio.rate(),audio.channels());
    }
    public static Map<String,Object> scope(NativeAudio.Clip audio){return NativeAudio.metrics(audio,0,.025);}
    public static Map<String,Object> micPreview(NativeAudio.Clip audio){
        int n=Math.min(32768,audio.frames());double[] samples=new double[n];int offset=audio.frames()-n;
        for(int i=0;i<n;i++){int at=(offset+i)*audio.channels();samples[i]=audio.channels()==1?audio.samples()[at]:(audio.samples()[at]+(double)audio.samples()[at+1])*.5;}
        var pitch=NativeSignal.pitch(samples,audio.rate());
        Map<String,Object> result=new HashMap<>();result.put("audio",scope(audio));result.put("pitch_hz",pitch.hz());return result;
    }
    public static final class Oscillator implements AutoCloseable{
        private double leftPhase,rightPhase;
        private NativeAudio.Clip rendered;
        private Map<String,Object> settings;
        private final NativeAudio output=new NativeAudio();
        public Map<String,Object> render(double left,double right,double pan,double amp,double seconds,boolean loop){
            bounded(left,20,12000,"left frequency");bounded(right,20,12000,"right frequency");bounded(pan,0,1,"pan");bounded(amp,0,1,"amplitude");
            int frames=(int)Math.rint(bounded(seconds,.05,5,"duration")*RATE);
            if(loop){left=Math.rint(left*frames/RATE)*RATE/frames;right=Math.rint(right*frames/RATE)*RATE/frames;leftPhase=rightPhase=0;}
            double lstep=TAU*left/RATE,rstep=TAU*right/RATE,lamp=amp*Math.cos(pan*Math.PI/2),ramp=amp*Math.sin(pan*Math.PI/2);
            float[] samples=new float[frames*2];
            for(int i=0;i<frames;i++){samples[2*i]=(float)(lamp*Math.sin(leftPhase+i*lstep));samples[2*i+1]=(float)(ramp*Math.sin(rightPhase+i*rstep));}
            leftPhase=loop?0:phase(leftPhase+frames*lstep);rightPhase=loop?0:phase(rightPhase+frames*rstep);
            rendered=clip(samples);settings=Map.of("effective",List.of(left,right));return info();
        }
        public Map<String,Object> info(){
            Map<String,Object> result=new HashMap<>();result.put("phase",List.of(leftPhase,rightPhase));result.put("settings",settings);
            if(rendered!=null)result.put("audio",scope(rendered));return result;
        }
        public Map<String,Object> rewind(){leftPhase=rightPhase=0;rendered=null;settings=null;return info();}
        public NativeAudio.Clip rendered(){if(rendered==null)throw new IllegalStateException("Render a block first");return rendered;}
        public double audition()throws Exception{output.install(faded(rendered()),"Oscillator");return output.play("default",.12,0);}
        public String save(Path path)throws Exception{output.install(rendered(),"Oscillator");return output.save(path);}
        public void stop(){output.stopPlayback();}
        public void close(){output.close();}
    }
    public static final class Mixer implements AutoCloseable{
        private volatile Map<String,Target> targets=Map.of();
        private Map<String,Voice> offline=Map.of();
        private NativeAudio.Clip rendered,micMix;
        private final NativeAudio preview=new NativeAudio();
        private volatile String status="stopped",error;
        private volatile double monitor=.12;
        private volatile long blocks;
        private volatile List<Double> peak=List.of(0.,0.);
        private volatile boolean stopping,closed;
        private volatile Thread thread;
        private volatile SourceDataLine line;
        public void replace(List<Object> rows){targets=NativeTones.targets(rows);}
        public Map<String,Object> step(int ms){
            bounded(ms,5,500,"block milliseconds");
            Block block=mix((int)Math.rint(ms*RATE/1000.),targets,offline);rendered=block.audio();offline=block.next();return info();
        }
        public Map<String,Object> reset(){offline=Map.of();rendered=null;return info();}
        public Map<String,Object> info(){
            Map<String,Object> m=new HashMap<>();m.put("live",status);m.put("error",error);m.put("blocks",blocks);m.put("live_peak",peak);
            if(rendered!=null)m.put("audio",scope(rendered));return m;
        }
        private void requireStopped(){if(!status.equals("stopped"))throw new IllegalStateException("Stop the live mixer first");}
        public double preview(double seconds,double volume)throws Exception{
            requireStopped();int frames=(int)Math.rint(bounded(seconds,.1,5,"seconds")*RATE);bounded(volume,0,.5,"monitor");
            int attack=Math.min(BLOCK,frames/3);Map<String,Target> snapshot=targets;
            Block a=mix(attack,snapshot,Map.of()),b=mix(frames-2*attack,snapshot,a.next()),c=mix(attack,Map.of(),b.next());
            float[] data=new float[frames*2];int pos=0;
            for(Block block:List.of(a,b,c)){float[] source=block.audio().samples();System.arraycopy(source,0,data,pos,source.length);pos+=source.length;}
            preview.install(faded(clip(data)),"Mixer preview");return preview.play("default",volume,0);
        }
        public Map<String,Object> micMix(NativeAudio.Clip source,double gain){
            bounded(gain,0,1,"microphone gain");
            // Convert capture to 44.1 kHz, preserve stereo or duplicate mono, then add a fresh tone block.
            NativeAudio.Clip input=NativeAudio.transform(source,1,false,RATE);
            int n=input.frames();if(n==0)throw new IllegalArgumentException("No captured samples");
            float[] data=mix(n,targets,Map.of()).audio().samples();
            for(int i=0;i<n;i++)for(int c=0;c<2;c++)data[2*i+c]+=gain*input.samples()[i*input.channels()+Math.min(c,input.channels()-1)];
            micMix=clip(data);return Map.of("audio",scope(micMix));
        }
        public double auditionMic()throws Exception{
            requireStopped();if(micMix==null)throw new IllegalStateException("Mix captured microphone audio first");
            preview.install(faded(micMix),"Microphone and tones");return preview.play("default",.12,0);
        }
        public synchronized Map<String,Object> start(double volume){
            if(closed||thread!=null&&thread.isAlive())throw new IllegalStateException("Live mixer unavailable or running");
            monitor=bounded(volume,0,.5,"monitor");stopping=false;status="starting";error=null;blocks=0;peak=List.of(0.,0.);
            thread=new Thread(this::live,"native-tone-mixer");thread.setDaemon(true);thread.start();return info();
        }
        private void live(){
            SourceDataLine output=null;
            try{
                AudioFormat format=NativeAudio.format(RATE,2);
                if(stopping||closed)return;
                output=AudioSystem.getSourceDataLine(format);output.open(format,BLOCK*4*4);line=output;
                if(stopping||closed)return;
                output.start();status="playing";
                long deadline=System.nanoTime()+60_000_000_000L;
                Map<String,Voice> previous=Map.of();
                while(!stopping&&!closed&&System.nanoTime()<deadline){
                    Block b=mix(BLOCK,targets,previous);previous=b.next();
                    double l=0,r=0;float[] samples=b.audio().samples();
                    for(int i=0;i<samples.length;i+=2){l=Math.max(l,Math.abs(samples[i]));r=Math.max(r,Math.abs(samples[i+1]));}
                    byte[] pcm=NativeAudio.encode(b.audio(),0,BLOCK,monitor);
                    if(output.write(pcm,0,pcm.length)!=pcm.length&&!stopping)throw new IllegalStateException("Incomplete audio output");
                    peak=List.of(l,r);blocks++;
                }
                if(!closed&&output.isOpen()){
                    Block tail=mix(BLOCK,Map.of(),previous);byte[] pcm=NativeAudio.encode(tail.audio(),0,BLOCK,monitor);
                    output.write(pcm,0,pcm.length);output.drain();
                }
            }catch(Exception e){if(!stopping&&!closed)error=e.toString();}
            finally{if(output!=null)output.close();line=null;status="stopped";peak=List.of(0.,0.);}
        }
        public Map<String,Object> monitor(double volume){monitor=bounded(volume,0,.5,"monitor");return info();}
        public Map<String,Object> stop(){
            stopping=true;Thread t=thread;
            if(t!=null&&t.isAlive()){
                status="stopping";
                try{t.join(1200);if(t.isAlive()){SourceDataLine current=line;if(current!=null)current.close();t.join(800);}}
                catch(InterruptedException e){Thread.currentThread().interrupt();}
            }
            preview.stopPlayback();return info();
        }
        public void close(){closed=true;stopping=true;SourceDataLine current=line;if(current!=null)current.close();preview.close();}
    }
}
