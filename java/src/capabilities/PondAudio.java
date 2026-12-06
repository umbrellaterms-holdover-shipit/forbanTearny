package capabilities;

import javax.sound.sampled.*;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

/** One bounded, polyphonic stereo output. No microphone or file writes. */
public final class PondAudio implements AutoCloseable {
    static final int RATE=24000,BLOCK=480,MAX_VOICES=8;
    public record Space(double gain,double pan,double lowpass){}
    public static Space spatial(double sx,double sy,double lx,double ly){
        double dx=FilePond.delta(lx,sx,FilePond.WORLD),dy=FilePond.delta(ly,sy,FilePond.WORLD);
        double d=Math.hypot(dx,dy);
        return new Space(1/(1+Math.pow(d/85,1.55)),Math.max(-.92,Math.min(.92,dx/Math.max(65,d))),.045+.91/(1+d/65));
    }
    record Call(FileCreature.Motion motion,int organ,double x,double y){}
    static final class Voice{
        final byte[] pcm;final double x,y;int at;double filter;
        Voice(Call c){pcm=c.motion.audition(c.organ);x=c.x;y=c.y;}
    }
    final ArrayBlockingQueue<Call> pending=new ArrayBlockingQueue<>(MAX_VOICES);
    record Listener(double x,double y){}
    volatile Listener listener=new Listener(500,500);
    volatile boolean enabled=true,closed;
    volatile SourceDataLine line;
    Thread worker;
    final Consumer<Boolean> report;
    public PondAudio(Consumer<Boolean> report){this.report=report;}
    public void listener(double x,double y){listener=new Listener(x,y);}
    public void enabled(boolean value){enabled=value;if(!value)pending.clear();}
    public synchronized boolean emit(FileCreature.Motion motion,int organ,double x,double y){
        if(closed||!enabled)return false;
        if(worker==null){worker=new Thread(this::run,"pond-spatial-audio");worker.setDaemon(true);worker.start();}
        return pending.offer(new Call(motion.copy(),organ,x,y));
    }
    void run(){
        ArrayList<Voice> voices=new ArrayList<>();
        byte[] block=new byte[BLOCK*4];
        try{
            AudioFormat format=new AudioFormat(RATE,16,2,true,false);
            SourceDataLine out=AudioSystem.getSourceDataLine(format);line=out;
            try{out.open(format,BLOCK*4*4);if(closed)return;out.start();report.accept(true);
                while(!closed){
                    if(!enabled){voices.clear();pending.clear();}
                    if(voices.isEmpty()){
                        Call next=pending.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);
                        if(next!=null&&enabled)voices.add(new Voice(next));
                        if(voices.isEmpty())continue;
                    }
                    Call c;while(voices.size()<MAX_VOICES&&(c=pending.poll())!=null)voices.add(new Voice(c));
                    Listener l=listener;double[] left=new double[BLOCK],right=new double[BLOCK];
                    for(Voice v:voices){
                        Space s=spatial(v.x,v.y,l.x,l.y);
                        double a=s.gain*Math.sqrt((1-s.pan)/2),b=s.gain*Math.sqrt((1+s.pan)/2);
                        for(int i=0;i<BLOCK&&v.at<v.pcm.length;i++){
                            double sample=(short)((v.pcm[v.at]&255)|(v.pcm[v.at+1]<<8))/32768.0;v.at+=2;
                            v.filter+=s.lowpass*(sample-v.filter);left[i]+=a*v.filter;right[i]+=b*v.filter;
                        }
                    }
                    voices.removeIf(v->v.at>=v.pcm.length);
                    for(int i=0;i<BLOCK;i++){int a=(int)(Math.tanh(left[i]*.8)*32767),b=(int)(Math.tanh(right[i]*.8)*32767);
                        block[i*4]=(byte)a;block[i*4+1]=(byte)(a>>8);block[i*4+2]=(byte)b;block[i*4+3]=(byte)(b>>8);}
                    if(!enabled)java.util.Arrays.fill(block,(byte)0);
                    out.write(block,0,block.length);
                }
            }finally{out.close();}
        }catch(Exception e){if(!closed)report.accept(false);}
        finally{line=null;pending.clear();}
    }
    public void close(){closed=true;pending.clear();SourceDataLine s=line;if(s!=null){Thread t=new Thread(s::close,"pond-audio-close");t.setDaemon(true);t.start();}if(worker!=null)worker.interrupt();}
}
