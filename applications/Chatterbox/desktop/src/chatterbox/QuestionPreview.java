package chatterbox;
import java.nio.file.Path;
import java.util.function.Consumer;
import javax.sound.sampled.*;

/** Independent, full-length, non-spatial preview using the same PCM decoder as OpenAL. */
final class QuestionPreview {
    private long serial;private SourceDataLine active;
    synchronized void stop(){serial++;if(active!=null){active.stop();active.close();active=null;}}
    void play(Path wav,Consumer<Exception> error){final long id;synchronized(this){stop();id=serial;}Thread.startVirtualThread(()->{SourceDataLine line=null;try{float[] pcm=Pcm.samples(wav);if(pcm.length==0)throw new java.io.IOException("Empty speech audio");var fmt=new AudioFormat(Pcm.RATE,16,1,true,false);line=AudioSystem.getSourceDataLine(fmt);line.open(fmt);synchronized(this){if(id!=serial)return;active=line;line.start();}byte[] block=new byte[4096];for(int i=0;i<pcm.length;){synchronized(this){if(id!=serial)return;}int n=Math.min(block.length/2,pcm.length-i);for(int j=0;j<n;j++){int value=(short)(Math.max(-1,Math.min(1,pcm[i+j]))*32767);block[2*j]=(byte)value;block[2*j+1]=(byte)(value>>8);}if(line.write(block,0,2*n)!=2*n)return;i+=n;}line.drain();}catch(Exception ex){synchronized(this){if(id==serial)error.accept(ex);}}finally{if(line!=null)line.close();synchronized(this){if(id==serial)active=null;}}});}
}
