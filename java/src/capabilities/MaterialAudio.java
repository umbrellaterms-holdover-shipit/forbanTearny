package capabilities;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import javax.sound.sampled.*;

/** Explicit material-to-audio conversions. A WAV is self-describing;
 * arbitrary material is never implicitly treated as PCM. */
public final class MaterialAudio {
    private MaterialAudio(){}
    public static final int MAX_FRAMES=480000;
    public static byte[] sonify(MaterialShelf.Material material,int rate)throws IOException{
        if(rate!=8000&&rate!=24000&&rate!=48000)throw new IllegalArgumentException("Sample rate");
        byte[] source=material.bytes();int n=Math.min(MAX_FRAMES,source.length);float[] samples=new float[n];
        for(int i=0;i<n;i++)samples[i]=((source[(material.offset()+i)%source.length]&255)-128)/128f;
        return wav(samples,rate);
    }
    public static byte[] wav(float[] samples,int rate)throws IOException{
        if(samples.length==0||samples.length>MAX_FRAMES||rate<1000||rate>192000)throw new IllegalArgumentException("Audio bounds");
        byte[] data=new byte[samples.length*2];
        for(int i=0;i<samples.length;i++){
            if(!Float.isFinite(samples[i]))throw new IllegalArgumentException("Nonfinite sample");
            int s=(int)Math.max(-32768,Math.min(32767,Math.round(samples[i]*32768.0)));
            data[2*i]=(byte)s;data[2*i+1]=(byte)(s>>8);
        }
        var out=new ByteArrayOutputStream(data.length+64);
        try(var stream=new AudioInputStream(new ByteArrayInputStream(data),new AudioFormat(rate,16,1,true,false),samples.length)){
            AudioSystem.write(stream,AudioFileFormat.Type.WAVE,out);
        }return out.toByteArray();
    }
    public static byte[] exactWav(MaterialShelf.Material material)throws IOException{
        if(material.offset()!=0)throw new IOException("WAV requires offset zero");
        byte[] bytes=material.bytes();
        try{
            if(AudioSystem.getAudioFileFormat(new ByteArrayInputStream(bytes)).getType()!=AudioFileFormat.Type.WAVE)throw new IOException("Not WAV");
            try(var in=AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes))){
                var f=in.getFormat();long frames=in.getFrameLength();
                if(frames<1||frames>MAX_FRAMES||!Float.isFinite(f.getSampleRate())||f.getSampleRate()<1000||f.getSampleRate()>192000||f.getChannels()<1||f.getChannels()>32)throw new IOException("Unsupported WAV bounds");
                // Check decoding can be performed, including the declared frame count.
                int stride=f.getChannels()*2;
                try(var pcm=AudioSystem.getAudioInputStream(new AudioFormat(f.getSampleRate(),16,f.getChannels(),true,false),in)){
                    byte[] block=new byte[stride*1024];long count=0;
                    for(int n;(n=pcm.read(block))!=-1;){count+=n;if(count>frames*stride)throw new IOException("Unexpected WAV length");}
                    if(count!=frames*stride)throw new IOException("Truncated WAV");
                }
            }
        }catch(UnsupportedAudioFileException|IllegalArgumentException e){throw new IOException("Unsupported WAV",e);}
        return bytes;
    }
    public static Path retain(Path directory,byte[] wav)throws IOException{
        if(wav.length==0||wav.length>MaterialShelf.MAX_BYTES)throw new IOException("WAV size");
        String identity=new MaterialShelf.Material("Audio","",wav,0).identity();
        Files.createDirectories(directory);Path target=directory.resolve(identity+".wav");
        if(Files.exists(target)){
            if(Files.size(target)!=wav.length||!Arrays.equals(Files.readAllBytes(target),wav))throw new IOException("Audio cache conflict");
            return target;
        }
        Path temp=Files.createTempFile(directory,"audio-",".tmp");
        try{Files.write(temp,wav);try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,target);}
            catch(FileAlreadyExistsException e){if(Files.size(target)!=wav.length||!Arrays.equals(Files.readAllBytes(target),wav))throw e;}
            return target;
        }finally{Files.deleteIfExists(temp);}
    }
}
