package chatterbox;

import javax.sound.sampled.*;
import java.nio.file.Path;

final class Pcm {
    static final int RATE=PortablePcm.RATE;
    static double gain(double d){return PortablePcm.gain(d);}
    static double pan(double dx,double dy){return PortablePcm.pan(dx,dy);}
    static float[] samples(Path path)throws Exception{
        try(var in=AudioSystem.getAudioInputStream(path.toFile())){
            float rate=in.getFormat().getSampleRate();int channels=in.getFormat().getChannels();
            AudioFormat f=new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,rate,16,channels,channels*2,rate,false);
            try(var pcm=AudioSystem.getAudioInputStream(f,in)){
                return PortablePcm.mono16(pcm.readAllBytes(),channels,rate);
            }
        }
    }
}
