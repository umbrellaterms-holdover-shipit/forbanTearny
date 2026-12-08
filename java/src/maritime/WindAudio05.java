package maritime;

import java.util.*;
import javax.sound.sampled.*;

/** The game publishes immutable listener snapshots. Profile preparation and
 * audio streaming run on separate daemon workers; neither accesses the world. */
final class WindAudio05 implements AutoCloseable {
    record Source(Genome genome,double gain,double pan){}
    final Object lock=new Object();
    List<Source> requested=List.of();
    long version;
    volatile List<Wind05.Voice> prepared=List.of();
    volatile boolean running=true;
    volatile String status="Starting";
    volatile SourceDataLine line;
    final Thread profiles,output;
    WindAudio05(){
        profiles=new Thread(this::prepare,"wind-profiles");profiles.setDaemon(true);
        output=new Thread(this::play,"wind-audio");output.setDaemon(true);
        profiles.start();output.start();
    }
    void publish(List<Source> sources){
        if(!running)return;
        synchronized(lock){
            if(sources.isEmpty())prepared=List.of();
            if(requested.equals(sources))return;
            requested=List.copyOf(sources);version++;lock.notifyAll();
        }
    }
    void prepare(){
        var cache=new LinkedHashMap<String,Wind05.Profile>(64,.75f,true);long seen=-1;
        while(running){
            List<Source> sources;
            synchronized(lock){
                try{while(running&&version==seen)lock.wait();}
                catch(InterruptedException e){return;}
                if(!running)return;
                seen=version;sources=requested;
            }
            var next=new ArrayList<Wind05.Voice>();
            for(var s:sources){
                if(!running)return;
                String key=s.genome.hash;
                if(s.genome.size==0)continue;
                var profile=cache.get(key);
                if(profile==null){
                    profile=Wind05.profile(key);
                    cache.put(key,profile);while(cache.size()>128)cache.remove(cache.keySet().iterator().next());
                }
                next.add(new Wind05.Voice(key,profile,s.gain,s.pan));
            }
            synchronized(lock){if(running&&seen==version)prepared=List.copyOf(next);}
        }
    }
    void play(){
        var mixer=new Wind05.Mixer();byte[] buffer=new byte[512*4];
        try(var device=AudioSystem.getSourceDataLine(new AudioFormat(Wind05.RATE,16,2,true,false))){
            line=device;device.open(new AudioFormat(Wind05.RATE,16,2,true,false),buffer.length*4);
            if(!running)return;
            device.start();status="Playing";
            while(running){mixer.targets(prepared);mixer.render(buffer);device.write(buffer,0,buffer.length);}
        }catch(Exception e){
            if(running){status="Unavailable: "+e.getMessage();System.err.println("Wind audio "+status);}
        }finally{line=null;}
    }
    public void close(){
        running=false;synchronized(lock){lock.notifyAll();}
        profiles.interrupt();output.interrupt();
        var device=line;if(device!=null){device.stop();device.flush();device.close();}
    }
}
