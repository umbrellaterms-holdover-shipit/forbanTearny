import capabilities.MaterialAudio;
import capabilities.MaterialShelf;
import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
public final class MaterialAudioTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var m=new MaterialShelf.Material("Three","Atlas",new byte[]{0,(byte)128,(byte)255},1);
        byte[] wav=MaterialAudio.sonify(m,24000);
        try(var in=AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))){
            check(in.getFormat().getSampleRate()==24000&&in.getFormat().getChannels()==1&&in.getFrameLength()==3);
            byte[] pcm=in.readAllBytes();check(Arrays.equals(pcm,new byte[]{0,0,0,127,0,(byte)128}));
        }
        var exact=new MaterialShelf.Material("Wave","Overtone",wav,0);
        check(Arrays.equals(wav,MaterialAudio.exactWav(exact)));
        try{MaterialAudio.exactWav(m);throw new AssertionError("Accepted arbitrary bytes");}catch(IOException expected){}
        byte[] truncated=Arrays.copyOf(wav,wav.length-2);
        try{MaterialAudio.exactWav(new MaterialShelf.Material("Truncated","",truncated,0));throw new AssertionError("Accepted truncation");}catch(IOException expected){}
        Path dir=Files.createTempDirectory("material-audio");
        try{Path first=MaterialAudio.retain(dir,wav);check(first.equals(MaterialAudio.retain(dir,wav))&&Arrays.equals(Files.readAllBytes(first),wav));Files.delete(first);}
        finally{Files.deleteIfExists(dir);}
        System.out.println("MaterialAudioTest passed");
    }
}
