package ganglion;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Persist a mixer identity, not its transient index in the device list. */
final class Microphones {
    record Device(String id,String label,Mixer.Info info){public String toString(){return label;}}
    static final Device DEFAULT=new Device("","System default",null);
    static final String SYSTEM_OVERRIDE="system-default";
    static String effective(String selection,String appDefault){return selection.isBlank()?appDefault:SYSTEM_OVERRIDE.equals(selection)?"":selection;}
    static String nodeLabel(String selection){return selection.isBlank()?"Ganglion default":SYSTEM_OVERRIDE.equals(selection)?"System default":label(selection);}
    static String nodeLabel(String selection,String appDefault){return selection.isBlank()?"Ganglion default · "+label(appDefault):nodeLabel(selection);}
    static String identity(Mixer.Info info){
        String raw=String.join("\n",info.getName(),info.getVendor(),info.getDescription(),info.getVersion());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
    static String label(String id){
        if(id==null||id.isBlank())return DEFAULT.label();
        try{return new String(Base64.getUrlDecoder().decode(id.substring(0,id.lastIndexOf('.'))),StandardCharsets.UTF_8).split("\n",2)[0];}
        catch(RuntimeException ex){return id;}
    }
    static List<Device> devices(){
        ArrayList<Device> result=new ArrayList<>();result.add(DEFAULT);Map<String,Integer> duplicates=new HashMap<>();
        for(Mixer.Info info:AudioSystem.getMixerInfo()){
            String key=identity(info);int index=duplicates.merge(key,1,Integer::sum);
            try{
                Mixer mixer=AudioSystem.getMixer(info);
                boolean capture=Arrays.stream(mixer.getTargetLineInfo()).anyMatch(l->TargetDataLine.class.isAssignableFrom(l.getLineClass()));
                if(!capture)for(AudioFormat f:formats())if(mixer.isLineSupported(new DataLine.Info(TargetDataLine.class,f))){capture=true;break;}
                if(capture)result.add(new Device(key+"."+index,info.getName()+(index>1?" ("+index+")":""),info));
            }catch(IllegalArgumentException|SecurityException ignored){}
        }
        return List.copyOf(result);
    }
    static Device resolve(String id,List<Device> devices)throws IOException{
        return devices.stream().filter(d->d.id.equals(id)).findFirst().orElseThrow(()->new IOException("Selected microphone is unavailable: "+label(id)+". Reconnect it or choose another input device."));
    }
    static List<AudioFormat> formats(){
        ArrayList<AudioFormat> result=new ArrayList<>();
        for(int rate:new int[]{48000,44100})for(int channels:new int[]{1,2})result.add(new AudioFormat(rate,16,channels,true,false));
        return result;
    }
    static TargetDataLine open(String id)throws IOException{
        Device device=resolve(id,devices());String last="no supported PCM capture format";
        for(AudioFormat f:formats()){
            TargetDataLine line=null;
            try{
                line=device.info==null?AudioSystem.getTargetDataLine(f):AudioSystem.getTargetDataLine(f,device.info);
                line.open(f,4096);return line;
            }catch(Exception ex){last=Objects.toString(ex.getMessage(),ex.toString());if(line!=null)line.close();}
        }
        throw new IOException("Cannot open "+device.label+" at 48 or 44.1 kHz: "+last);
    }
    /** Linear streaming resampling to the engine's 48 kHz sample clock. */
    static final class Resampler {
        final double step;double next;long position;float previous;boolean started;
        Resampler(float rate){step=rate/48000.0;}
        void accept(float x,java.util.function.DoubleConsumer sink){
            if(!started){started=true;previous=x;sink.accept(x);next=step;return;}
            position++;
            while(next<=position+1e-9){double fraction=next-(position-1);sink.accept(previous+(x-previous)*fraction);next+=step;}
            previous=x;
        }
    }
}
