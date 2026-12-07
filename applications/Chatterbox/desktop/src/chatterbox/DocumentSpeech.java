package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import javax.sound.sampled.*;

/** Per-document read-aloud operation, separate from the spatial field. */
final class DocumentSpeech implements AutoCloseable {
    private Thread worker;
    private SourceDataLine active;
    private long generation;
    synchronized boolean running(){return worker!=null;}
    synchronized void stop(){
        generation++;
        Thread previous=worker;worker=null;
        if(previous!=null)previous.interrupt();
        if(active!=null){active.stop();active.close();active=null;}
    }
    synchronized void start(Map<String,Object> profile,String text,Consumer<String> status){
        stop();
        long id=generation;
        worker=Thread.ofVirtual().unstarted(()->run(id,profile,text,status));worker.start();
    }
    private synchronized boolean current(long id){return generation==id&&!Thread.currentThread().isInterrupted();}
    private void report(long id,Consumer<String> status,String message){if(current(id))status.accept(message);}
    private void run(long id,Map<String,Object> profile,String text,Consumer<String> status){
        Path folder=null;
        try{
            var chunks=chunks(text,1200);
            if(chunks.isEmpty()){report(id,status,"No readable text");return;}
            folder=Files.createTempDirectory("chatterbox-read-");
            for(int i=0;i<chunks.size()&&current(id);i++){
                Path wav=folder.resolve("part.wav");
                report(id,status,"Preparing passage "+(i+1)+" / "+chunks.size());
                Speech.render(profile,chunks.get(i),wav);
                if(!current(id))return;
                report(id,status,"Reading passage "+(i+1)+" / "+chunks.size());
                play(id,wav);Files.deleteIfExists(wav);
            }
            report(id,status,"Finished reading");
        }catch(Exception ex){report(id,status,"Read aloud: "+Objects.toString(ex.getMessage(),ex.toString()));}
        finally{
            if(folder!=null)try(var files=Files.list(folder)){for(Path p:files.toList())Files.deleteIfExists(p);}catch(IOException ignored){}
            if(folder!=null)try{Files.deleteIfExists(folder);}catch(IOException ignored){}
            synchronized(this){if(generation==id)worker=null;}
        }
    }
    private void play(long id,Path wav)throws Exception{
        float[] pcm=Pcm.samples(wav);if(!current(id))return;
        var format=new AudioFormat(Pcm.RATE,16,1,true,false);
        SourceDataLine line=AudioSystem.getSourceDataLine(format);
        try{
            line.open(format);
            synchronized(this){if(!current(id))return;active=line;line.start();}
            byte[] buffer=new byte[4096];
            for(int i=0;i<pcm.length&&current(id);){
                int n=Math.min(buffer.length/2,pcm.length-i);
                for(int j=0;j<n;j++){int value=(short)(Math.max(-1,Math.min(1,pcm[i+j]))*32767);buffer[j*2]=(byte)value;buffer[j*2+1]=(byte)(value>>8);}
                if(line.write(buffer,0,n*2)!=n*2)break;i+=n;
            }
            if(current(id))line.drain();
        }finally{
            line.close();synchronized(this){if(active==line)active=null;}
        }
    }
    static List<String> chunks(String raw,int max){
        if(max<2)throw new IllegalArgumentException("Invalid chunk size");
        var out=new ArrayList<String>();String text=raw.strip();int start=0;
        while(start<text.length()){
            int end=Math.min(start+max,text.length());
            if(end<text.length()){
                int boundary=end;
                while(boundary>start+max/2&&!Character.isWhitespace(text.charAt(boundary)))boundary--;
                if(boundary>start+max/2)end=boundary;
                if(end>start&&Character.isHighSurrogate(text.charAt(end-1))&&Character.isLowSurrogate(text.charAt(end)))end--;
            }
            String part=text.substring(start,end).strip();if(!part.isEmpty())out.add(part);start=end;
            while(start<text.length()&&Character.isWhitespace(text.charAt(start)))start++;
        }
        return out;
    }
    @Override public void close(){stop();}
}
