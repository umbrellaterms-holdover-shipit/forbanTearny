import javax.sound.sampled.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** A looping, bounded-memory mono stream. The graph receives a rolling sample window.
 * Monitoring receives the complete newly consumed interval, rather than a stretched window.
 */
final class AudioFile implements AutoCloseable {
    final String path,root,python;
    private InputStream input;
    private Process decoder;
    private boolean usePython,closed;
    private int channels,rate,write,count;
    private double fractional;
    private Microphones.Resampler streamResampler;
    private final SampleStream converted=new SampleStream(48000*2);
    private final float[] ring=new float[8192];
    private final byte[] readBuffer=new byte[8192*2*32];
    float[] block=new float[0];
    AudioFile(String path,String root,String python)throws IOException{
        this.path=path;this.root=root;this.python=python;
        if(path.isBlank())throw new IOException("Choose an audio file");
        if(!Files.isRegularFile(Path.of(path)))throw new IOException("Audio file not found: "+path);
        try{openNative();}
        catch(Exception nativeError){
            release();usePython=true;
            try{openPython();}
            catch(Exception ex){release();throw new IOException("Cannot decode "+path+"; Java Sound: "+nativeError.getMessage()+"; existing Python decoder: "+ex.getMessage(),ex);}
        }
    }
    private void openNative()throws Exception{
        AudioInputStream original=AudioSystem.getAudioInputStream(new File(path));
        try{
            AudioFormat f=original.getFormat();channels=f.getChannels();rate=Math.round(f.getSampleRate());
            checkFormat();
            AudioFormat pcm=new AudioFormat(rate,16,channels,true,false);
            input=AudioSystem.getAudioInputStream(pcm,original);
        }catch(Exception ex){original.close();throw ex;}
    }
    private void checkFormat()throws IOException{
        if(channels<1||channels>32||rate<1||rate>384000)throw new IOException("Unsupported sample rate or channel count: "+rate+" / "+channels);
    }
    private void openPython()throws Exception{
        Path dir=Path.of(root).toAbsolutePath().normalize(),script=dir.resolve("apps/ganglion/audio_stream.py");
        if(!Files.isRegularFile(script))throw new IOException("Pull forbanTearny: missing audio_stream.py");
        Path executable=Engine.detectPython(dir,python);
        ProcessBuilder pb=new ProcessBuilder(executable.toString(),"-u",script.toString()).directory(dir.toFile());
        pb.environment().remove("PYTHONHOME");pb.environment().remove("PYTHONPATH");
        pb.environment().put("VIRTUAL_ENV",executable.getParent().getParent().toString());
        String pathKey=pb.environment().keySet().stream().filter(k->k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        pb.environment().put(pathKey,executable.getParent()+File.pathSeparator+pb.environment().getOrDefault(pathKey,""));
        pb.environment().put("GANGLION_AUDIO_FILE",Path.of(path).toAbsolutePath().toString());
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        decoder=pb.start();input=new BufferedInputStream(decoder.getInputStream());
        InputStream stream=input;
        FutureTask<String> task=new FutureTask<>(()->readHeader(stream));
        Thread thread=new Thread(task,"audio-decoder-header");thread.setDaemon(true);thread.start();
        String header;
        try{header=task.get(20,TimeUnit.SECONDS);}catch(Exception ex){task.cancel(true);throw new IOException("Audio decoder did not respond",ex);}
        if(!header.startsWith("OK\t"))throw new IOException(header.startsWith("ERR\t")?header.substring(4):"Invalid decoder header: "+header);
        rate=Integer.parseInt(header.substring(3));channels=1;checkFormat();
    }
    static String readHeader(InputStream in)throws IOException{
        ByteArrayOutputStream header=new ByteArrayOutputStream();
        for(int i=0;i<8192;i++){int b=in.read();if(b<0)throw new IOException("Audio decoder exited without a header");if(b=='\n')return header.toString(StandardCharsets.UTF_8);header.write(b);}
        throw new IOException("Decoder header too long");
    }
    private void rewind()throws IOException{
        release();
        try{if(usePython)openPython();else openNative();}
        catch(Exception ex){release();throw new IOException("Cannot loop audio: "+ex.getMessage(),ex);}
    }
    float[] next(int n,int interval)throws IOException{
        if(closed)throw new IOException("Audio stream closed");
        if(n<1||n>ring.length)throw new IOException("Invalid audio window");
        // Keep fractional source frames across ticks; avoid cumulative rounding drift.
        double exact=rate*interval/1000.0+fractional;
        int frames=(int)exact;fractional=exact-frames;
        readFrames(frames);
        float[] window=new float[n];int copy=Math.min(count,n);
        for(int i=0;i<copy;i++)window[n-copy+i]=ring[(write-copy+i+ring.length)%ring.length];
        return window;
    }
    float[] streamFrames(int frames)throws IOException{
        if(closed||frames<1||frames>240000)throw new IOException("Invalid stream block");
        if(rate==48000)return readFrames(frames);
        if(streamResampler==null)streamResampler=new Microphones.Resampler(rate);
        float[] out=new float[frames];int pos=0;
        while(pos<frames){
            if(converted.available()==0){int request=Math.max(2,Math.min(1024,(int)Math.ceil((frames-pos)*rate/48000.0)));for(float x:readFrames(request))streamResampler.accept(x,converted::append);}
            int count=Math.min(frames-pos,converted.available());if(count==0)continue;
            float[] block=converted.take(count);System.arraycopy(block,0,out,pos,count);pos+=count;
        }
        return out;
    }
    private float[] readFrames(int frames)throws IOException{
        float[] next=new float[frames];int done=0;boolean rewound=false;
        while(done<frames){
            int stride=channels*2,take=Math.min(frames-done,readBuffer.length/stride);
            int wanted=take*stride,got=0;
            while(got<wanted){
                int read=input.read(readBuffer,got,wanted-got);
                if(read<0)break;
                if(read==0)throw new IOException("Decoder returned no complete audio frame");
                got+=read;
            }
            if(got%stride!=0)throw new IOException("Truncated audio frame");
            int actual=got/stride;
            for(int i=0;i<actual;i++){
                float sum=0;for(int c=0;c<channels;c++){int j=i*stride+c*2;sum+=(short)((readBuffer[j]&255)|(readBuffer[j+1]<<8))/32768f;}
                float value=sum/channels;next[done++]=value;ring[write]=value;write=(write+1)%ring.length;count=Math.min(ring.length,count+1);
            }
            if(actual>0)rewound=false;
            if(got<wanted){
                if(rewound)throw new IOException("Audio file contains no samples");
                if(usePython&&decoder!=null&&!decoder.isAlive()&&decoder.exitValue()!=0)throw new IOException("Audio decoder failed during streaming");
                rewind();rewound=true;
            }
        }
        block=next;return next;
    }
    byte[] monitor(int interval){return AudioOutput.pcm(block,new int[]{block.length},interval);}
    private void release(){
        if(decoder!=null){
            decoder.descendants().forEach(ProcessHandle::destroyForcibly);
            decoder.destroyForcibly();decoder=null;
        }
        if(input!=null){try{input.close();}catch(IOException ignored){}input=null;}
    }
    public void close(){closed=true;release();}
}
