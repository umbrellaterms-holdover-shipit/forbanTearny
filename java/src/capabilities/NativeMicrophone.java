package capabilities;
import javax.sound.sampled.TargetDataLine;
import java.util.Arrays;

public final class NativeMicrophone implements AutoCloseable{
    private volatile TargetDataLine line;
    private volatile Thread thread;
    private volatile boolean stop=true,closed;
    private volatile String error;
    private byte[] ring=new byte[0];
    private int write,filled,rate,channels;
    public boolean running(){Thread t=thread;return t!=null&&t.isAlive();}
    public String error(){return error;}
    public synchronized double seconds(){return ring.length==0?0:filled/(double)(rate*channels*2);}
    public synchronized void start(Object device,int rate,int channels)throws Exception{
        if(closed||running())throw new IllegalStateException("Microphone unavailable or already running");
        if(channels<1||channels>2||rate<8000||rate>96000)throw new IllegalArgumentException("Unsupported capture format");
        TargetDataLine opened=NativeAudio.openInput(device,rate,channels);
        line=opened;this.rate=rate;this.channels=channels;ring=new byte[rate*channels*2*10];write=filled=0;error=null;stop=false;
        thread=new Thread(()->capture(opened),"native-microphone");thread.setDaemon(true);thread.start();
    }
    private void capture(TargetDataLine opened){
        byte[] block=new byte[Math.max(4,rate*channels*2/20/(channels*2)*(channels*2))];
        long deadline=System.nanoTime()+300_000_000_000L;
        try{
            while(!stop&&!closed&&System.nanoTime()<deadline){
                int n=opened.read(block,0,block.length);if(n<=0)break;
                synchronized(this){
                    int first=Math.min(n,ring.length-write);System.arraycopy(block,0,ring,write,first);
                    System.arraycopy(block,first,ring,0,n-first);write=(write+n)%ring.length;filled=Math.min(ring.length,filled+n);
                }
            }
        }catch(RuntimeException e){if(!stop&&!closed)error=e.getMessage();}
        finally{opened.close();stop=true;line=null;}
    }
    public synchronized NativeAudio.Clip snapshot(double seconds){
        if(filled==0)throw new IllegalStateException("No captured microphone audio");
        int n=Math.min(filled,(int)Math.round(seconds*rate)*channels*2);
        byte[] data=new byte[n];int from=Math.floorMod(write-n,ring.length),first=Math.min(n,ring.length-from);
        System.arraycopy(ring,from,data,0,first);System.arraycopy(ring,0,data,first,n-first);
        return NativeAudio.decode(data,rate,channels);
    }
    public void stop(){stop=true;TargetDataLine current=line;if(current!=null)current.close();}
    public void close(){closed=true;stop();}
}
