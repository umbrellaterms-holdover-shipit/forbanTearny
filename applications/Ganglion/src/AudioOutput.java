import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Playback consumes only explicitly timed mono audio packets from the execution graph. */
final class AudioOutput implements AutoCloseable {
    static final int RATE=48000;
    volatile String listening,recording,status="Audio idle";
    /** The engine reserves room before starting a block; the playback thread
     * releases that room only as samples are written to the audio device.
     * All operations are under the AudioOutput monitor. */
    static final class PlaybackQueue {
        final ArrayDeque<byte[]> packets=new ArrayDeque<>();
        int pendingFrames;
        boolean canAccept(int frames){
            return pendingFrames==0||(long)pendingFrames+frames<=Math.max(RATE/4,frames);
        }
        void add(byte[] pcm){packets.addLast(pcm);pendingFrames+=pcm.length/2;}
        byte[] take(){return packets.pollFirst();}
        void written(int bytes){pendingFrames=Math.max(0,pendingFrames-bytes/2);}
        void clear(){packets.clear();pendingFrames=0;}
    }
    private final PlaybackQueue queue=new PlaybackQueue();
    volatile long droppedBlocks;
    volatile boolean paced;
    private long lastProgress;
    static final long STALL_NANOS=5_000_000_000L;
    synchronized int pendingFrames(){return queue.pendingFrames;}
    synchronized boolean ready(int frames){
        if(listening==null){paced=false;return true;}
        if((speaker==null||queue.pendingFrames>0)&&System.nanoTime()-lastProgress>STALL_NANOS){
            stopListening();status="Playback device stalled; listening stopped. Graph continues. Click Listen to retry.";return true;
        }
        paced=!queue.canAccept(frames);
        return !paced;
    }
    boolean sonifyListening,sonifyRecording;
    private volatile SourceDataLine speaker;
    private volatile int generation;
    private WavWriter writer;
    synchronized void listen(String id){listen(id,false);}
    synchronized void listen(String id,boolean sonify){listen(id,sonify,OutputDevices.DEFAULT);}
    synchronized void listen(String id,boolean sonify,String device){
        stopListening();sonifyListening=sonify;listening=id;int ticket=++generation;lastProgress=System.nanoTime();status="Opening audio output";
        Thread thread=new Thread(()->play(ticket,device),"ganglion-listen");thread.setDaemon(true);thread.start();
    }
    private void play(int ticket,String device){
        SourceDataLine line=null;
        try{
            line=OutputDevices.open(device);
            AudioFormat fmt=line.getFormat();OutputDevices.Converter converter=new OutputDevices.Converter(fmt);
            synchronized(this){if(ticket!=generation)return;speaker=line;lastProgress=System.nanoTime();status="Playing · "+OutputDevices.label(device)+" · "+(int)fmt.getSampleRate()+" Hz / "+fmt.getChannels()+" ch";}
            line.start();
            while(ticket==generation){
                byte[] data;
                synchronized(this){
                    while(ticket==generation&&queue.packets.isEmpty())wait(100);
                    if(ticket!=generation)break;
                    data=queue.take();
                }
                for(int offset=0;offset<data.length&&ticket==generation;){
                    // Limit a blocking write to ~20 ms of audio, including when the
                    // graph emits multi-second blocks. Partial writes are supported.
                    int n=Math.min(1920,data.length-offset);
                    byte[] converted=converter.convert(data,offset,n);
                    for(int sent=0;sent<converted.length&&ticket==generation;){
                        int wrote=line.write(converted,sent,converted.length-sent);
                        if(ticket!=generation)break;
                        if(wrote<=0||wrote%fmt.getFrameSize()!=0)throw new IOException("Audio device stopped accepting samples");
                        sent+=wrote;
                    }
                    offset+=n;
                    synchronized(this){if(ticket==generation){queue.written(n);lastProgress=System.nanoTime();}}
                }
            }
        }catch(Exception ex){synchronized(this){if(ticket==generation){generation++;listening=null;queue.clear();paced=false;notifyAll();status="Playback: "+ex.getMessage();}}}
        finally{if(line!=null)line.close();synchronized(this){if(speaker==line)speaker=null;}}
    }
    synchronized void stopListening(){generation++;listening=null;queue.clear();paced=false;notifyAll();SourceDataLine line=speaker;speaker=null;if(line!=null){Thread t=new Thread(line::close,"audio-close");t.setDaemon(true);t.start();}if(recording==null)status="Audio idle";}
    synchronized void startRecording(String id,Path path)throws IOException{startRecording(id,path,false);}
    synchronized void startRecording(String id,Path path,boolean sonify)throws IOException{
        if(writer!=null)throw new IOException("Stop the current recording first");
        writer=new WavWriter(path);sonifyRecording=sonify;recording=id;status="Recording · 0 samples";
    }
    synchronized Path stopRecording()throws IOException{
        if(writer==null)return null;WavWriter w=writer;writer=null;recording=null;
        try{w.close();status="Saved "+w.path.getFileName();return w.path;}
        catch(IOException e){status="Recording finalization failed: "+e.getMessage();throw e;}
    }
    synchronized void enqueue(byte[] pcm){if(listening==null)return;if(queue.pendingFrames==0)lastProgress=System.nanoTime();queue.add(pcm);notifyAll();}
    synchronized void accept(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,SampleStream.Stamp> stamps){accept(values,shapes,stamps,4800);}
    synchronized void accept(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,SampleStream.Stamp> stamps,int frames){
        String listen=listening,rec=recording;
        byte[] pcm=null;
        if(listen!=null&&values.containsKey(listen)){
            try{
                pcm=sonifyListening?sonified(values.get(listen),shapes.get(listen),frames):packet(values.get(listen),shapes.get(listen),stamps.get(listen));
                // Single engine producer. The pre-tick admission check bounds
                // pending audio without dropping or resampling a completed block.
                enqueue(pcm);
            }catch(IOException ex){status=ex.getMessage();}
        }
        if(rec!=null&&writer!=null&&values.containsKey(rec)){
            try{byte[] recorded=Objects.equals(rec,listen)&&pcm!=null&&sonifyRecording==sonifyListening?pcm:sonifyRecording?sonified(values.get(rec),shapes.get(rec),frames):packet(values.get(rec),shapes.get(rec),stamps.get(rec));writer.append(recorded);status=String.format(Locale.ROOT,"REC %.1f s",writer.bytes/2.0/RATE);}
            catch(IOException ex){status="Recording: "+ex.getMessage();}
        }
    }
    static byte[] sonified(float[] values,int[] shape,int frames)throws IOException{
        if(values==null||values.length==0||frames<1)throw new IOException("No numerical output to sonify");
        return nativePcm(SampleStream.sonify(values,shape,frames));
    }
    static byte[] packet(float[] values,int[] shape,SampleStream.Stamp stamp)throws IOException{
        if(stamp==null)throw new IOException("Tensor has no audio timing; connect Sonify to turn it into playable audio");
        if(shape==null||shape.length!=1||shape[0]!=stamp.frames()||stamp.sampleRate()!=RATE||values.length!=stamp.frames())
            throw new IOException("Audio requires mono samples; connect Audio Mix");
        return nativePcm(values);
    }
    /** Preserve the exact number, order, and 16-bit values of captured samples. */
    static byte[] nativePcm(float[] values){
        byte[] data=new byte[values.length*2];
        for(int i=0;i<values.length;i++){
            int sample=(int)Math.max(-32768,Math.min(32767,Math.round(values[i]*32768.0)));
            data[i*2]=(byte)sample;data[i*2+1]=(byte)(sample>>8);
        }
        return data;
    }
    static byte[] pcm(float[] values,int[] shape,int interval){
        int frames=Math.max(1,RATE*interval/1000);
        int channels=shape!=null&&shape.length==2?shape[1]:1;
        int length=values.length/channels;
        byte[] result=new byte[frames*2];if(length==0)return result;
        for(int i=0;i<frames;i++){
            double p=i*(length-1.0)/Math.max(1,frames-1);int a=(int)p,b=Math.min(length-1,a+1);double x=0;
            for(int c=0;c<channels;c++)x+=values[a*channels+c]*(1-(p-a))+values[b*channels+c]*(p-a);
            x/=channels;int v=(int)Math.round(Math.max(-1,Math.min(1,x))*32767);result[i*2]=(byte)v;result[i*2+1]=(byte)(v>>8);
        }
        return result;
    }
    public synchronized void close(){stopListening();try{stopRecording();}catch(IOException e){status=e.toString();}}
    static final class WavWriter implements AutoCloseable {
        final Path path;final RandomAccessFile file;long bytes;boolean closed;
        WavWriter(Path target)throws IOException{
            path=target.toAbsolutePath();Files.createFile(path);file=new RandomAccessFile(path.toFile(),"rw");
            try{header();}catch(IOException e){file.close();throw e;}
        }
        void le(int v,int n)throws IOException{for(int i=0;i<n;i++)file.write(v>>>(i*8));}
        void header()throws IOException{file.seek(0);file.writeBytes("RIFF");le((int)(36+bytes),4);file.writeBytes("WAVEfmt ");le(16,4);le(1,2);le(1,2);le(RATE,4);le(RATE*2,4);le(2,2);le(16,2);file.writeBytes("data");le((int)bytes,4);}
        void append(byte[] data)throws IOException{if(closed||data.length%2!=0||bytes+data.length>0xffffffffL-36)throw new IOException("Standard RIFF WAV format limit reached (about 4 GiB); start a new recording");file.seek(44+bytes);file.write(data);bytes+=data.length;}
        public void close()throws IOException{if(closed)return;closed=true;try{header();}finally{file.close();}}
    }
}
