package ganglion;

import javax.sound.sampled.*;
import java.io.*;
import java.util.*;

/** Output identities use the same persistent mixer fingerprint as microphones. */
final class OutputDevices {
    static final String DEFAULT="system-default";
    record Device(String id,String label,Mixer.Info info){public String toString(){return label;}}
    static final Device OFF=new Device("","Disabled (graph only)",null);
    static final Device SYSTEM=new Device(DEFAULT,"System default",null);
    static List<Device> devices(){
        ArrayList<Device> result=new ArrayList<>(List.of(OFF,SYSTEM));Map<String,Integer> duplicates=new HashMap<>();
        for(Mixer.Info info:AudioSystem.getMixerInfo()){
            String key=Microphones.identity(info);int number=duplicates.merge(key,1,Integer::sum);
            try{
                Mixer mixer=AudioSystem.getMixer(info);
                boolean playback=Arrays.stream(mixer.getSourceLineInfo()).anyMatch(l->SourceDataLine.class.isAssignableFrom(l.getLineClass()));
                if(!playback)for(AudioFormat f:formats())if(mixer.isLineSupported(new DataLine.Info(SourceDataLine.class,f))){playback=true;break;}
                if(playback)result.add(new Device(key+"."+number,info.getName()+(number>1?" ("+number+")":""),info));
            }catch(IllegalArgumentException|SecurityException ignored){}
        }
        return List.copyOf(result);
    }
    static String label(String id){return id==null||id.isBlank()?OFF.label():DEFAULT.equals(id)?SYSTEM.label():Microphones.label(id);}
    static Device resolve(String id,List<Device> list)throws IOException{
        if(id==null||id.isBlank())throw new IOException("Output disabled");
        return list.stream().filter(d->d.id().equals(id)).findFirst().orElseThrow(()->new IOException("Selected output unavailable: "+label(id)));
    }
    static List<AudioFormat> formats(){
        ArrayList<AudioFormat> list=new ArrayList<>();
        for(int rate:new int[]{48000,44100})for(int channels:new int[]{1,2})list.add(new AudioFormat(rate,16,channels,true,false));
        return list;
    }
    static SourceDataLine open(String id)throws IOException{
        Device d=resolve(id,devices());String last="No supported PCM output";
        for(AudioFormat f:formats()){
            SourceDataLine line=null;
            try{
                line=d.info()==null?AudioSystem.getSourceDataLine(f):AudioSystem.getSourceDataLine(f,d.info());
                line.open(f,4096*f.getFrameSize());return line;
            }catch(Exception ex){last=Objects.toString(ex.getMessage(),ex.toString());if(line!=null)line.close();}
        }
        throw new IOException("Cannot open "+d.label()+": "+last);
    }
    /** Continuous 48 kHz mono PCM to the negotiated device format. */
    static final class Converter{
        final int rate,channels;int phase,previous;boolean started;
        Converter(AudioFormat f){rate=(int)f.getSampleRate();channels=f.getChannels();}
        byte[] convert(byte[] input,int offset,int length){
            if(rate==48000&&channels==1)return Arrays.copyOfRange(input,offset,offset+length);
            ByteArrayOutputStream out=new ByteArrayOutputStream((length/2+1)*channels*2);
            for(int i=offset;i<offset+length;i+=2){
                int current=(short)((input[i]&255)|(input[i+1]<<8));
                if(!started){started=true;previous=current;}
                phase+=rate;
                if(phase>=48000){
                    phase-=48000;
                    double fraction=1-phase/(double)rate;
                    int sample=(int)Math.round(previous+(current-previous)*fraction);
                    for(int c=0;c<channels;c++){out.write(sample);out.write(sample>>8);}
                }
                previous=current;
            }
            return out.toByteArray();
        }
    }
}
