package chatterbox;

import java.nio.*;
import java.nio.file.*;
import static chatterbox.Json.s;
import java.util.*;
import java.util.concurrent.*;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

/** One native output/context, exclusively owned by one audio thread per vault.
 * Fields supply independent listener-relative positions and voice state.
 */
final class FieldAudio implements AutoCloseable {
    static final int TOTAL_VOICES=64, MAX_FIELDS=16;
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"chatter-openal");t.setDaemon(true);return t;});
    private final Engine engine;
    final ExplorationRecords records;
    private final ScheduledExecutorService catalogClock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"chatter-field-catalog");t.setDaemon(true);return t;});
    private volatile List<Map<String,Object>> ready=List.of();
    private volatile int playingCount;
    private final ExecutorService telemetry=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"chatter-field-telemetry");t.setDaemon(true);return t;});
    private final LinkedHashMap<SoundField,Long> active=new LinkedHashMap<>();
    private volatile boolean closed;
    private long device,context;
    private int voiceBudget=TOTAL_VOICES;
    FieldAudio(Engine engine,ExplorationRecords records){this.engine=engine;this.records=records;clock.scheduleWithFixedDelay(this::tick,0,25,TimeUnit.MILLISECONDS);catalogClock.scheduleWithFixedDelay(()->{if(playingCount>0)refreshCatalog();},0,2,TimeUnit.SECONDS);}
    private void refreshCatalog(){
        if(closed)return;
        try{ready=engine.listeningCatalog().stream().filter(c->Files.isRegularFile(engine.wav(s(c,"question")))).sorted(Comparator.comparing(c->s(c,"id"))).toList();}
        catch(RuntimeException ex){engine.diagnostics.exception("field catalog",ex);}
    }
    List<Map<String,Object>> readyCatalog(){return ready;}
    void requestCatalog(){if(!closed)try{catalogClock.execute(this::refreshCatalog);}catch(RejectedExecutionException ignored){}}
    private void submit(Runnable task){if(!closed)try{clock.execute(task);}catch(RejectedExecutionException ignored){}}
    void start(SoundField field,long epoch){submit(()->{
        if(!field.wantsAudio(epoch)){field.audioStopped(epoch,"Listening stopped");return;}
        if(active.size()>=MAX_FIELDS){field.audioStopped(epoch,"Too many simultaneous fields");return;}
        try{
            ensureContext();
            active.put(field,epoch);playingCount=active.size();
            field.audioStarted(epoch);
            if(playingCount==1)catalogClock.execute(this::refreshCatalog);
        }catch(Exception|LinkageError ex){
            fail(field,epoch,ex);
            if(active.isEmpty())releaseContext();
        }
    });}
    void stop(SoundField field,long epoch){submit(()->{
        if(Objects.equals(active.get(field),epoch))remove(field,epoch,"Listening stopped");
        else field.audioStopped(epoch,"Listening stopped");
        if(active.isEmpty())releaseContext();
    });}
    void record(Engine engine,String question,double audible,double near,String field,String session){
        try{telemetry.execute(()->{try{engine.record(question,audible,near,field,session);}catch(java.io.IOException ex){engine.diagnostics.exception("field telemetry",ex);}});}catch(RejectedExecutionException ignored){}
    }
    private void ensureContext(){
        if(context!=0)return;
        device=alcOpenDevice((ByteBuffer)null);
        if(device==0)throw new IllegalStateException("No OpenAL output device");
        var caps=ALC.createCapabilities(device);
        context=alcCreateContext(device,(IntBuffer)null);
        if(context==0||!alcMakeContextCurrent(context))throw new IllegalStateException("Cannot create OpenAL context");
        AL.createCapabilities(caps);
        alDistanceModel(AL_INVERSE_DISTANCE_CLAMPED);alListener3f(AL_POSITION,0,0,0);
        // ALC_MONO_SOURCES (ALC 1.1): honor the device's reported source budget.
        int reported=alcGetInteger(device,0x1010);
        voiceBudget=reported>0?Math.min(TOTAL_VOICES,reported):TOTAL_VOICES;
    }
    private void tick(){
        if(active.isEmpty())return;
        try{
            long now=System.nanoTime();
            for(var entry:new ArrayList<>(active.entrySet()))
                if(!entry.getKey().wantsAudio(entry.getValue()))remove(entry.getKey(),entry.getValue(),"Listening stopped");
            if(active.isEmpty()){releaseContext();return;}
            int index=0;
            var targets=new LinkedHashMap<SoundField,Integer>();
            for(var field:active.keySet())targets.put(field,FieldMix.target(index++,active.size(),voiceBudget,FieldGeometry.MAX_SOURCES));
            // Release excess sources before another field tries to allocate them.
            for(var entry:new ArrayList<>(active.entrySet())){
                try{entry.getKey().shrinkVoices(targets.get(entry.getKey()),now);}
                catch(Exception|LinkageError ex){fail(entry.getKey(),entry.getValue(),ex);}
            }
            List<Map<String,Object>> snapshot=ready;
            for(var entry:new ArrayList<>(active.entrySet())){
                SoundField field=entry.getKey();
                int used=active.keySet().stream().mapToInt(SoundField::voiceCount).sum();
                int allowance=FieldMix.allowance(targets.get(field),field.voiceCount(),voiceBudget-used);
                try{field.audioTick(allowance,now,snapshot);}
                catch(Exception|LinkageError ex){fail(field,entry.getValue(),ex);}
            }
            double estimatedPeak=0;
            for(var field:active.keySet())estimatedPeak+=field.estimatedPeak();
            float scale=FieldMix.scale(estimatedPeak);
            for(var field:active.keySet())field.applyMix(scale);
            if(active.isEmpty())releaseContext();
        }catch(Exception|LinkageError ex){
            for(var entry:new ArrayList<>(active.entrySet()))fail(entry.getKey(),entry.getValue(),ex);
            releaseContext();
        }
    }
    private void remove(SoundField field,long epoch,String reason){
        active.remove(field);playingCount=active.size();
        try{field.releaseVoices(System.nanoTime());}
        finally{field.audioStopped(epoch,reason);}
    }
    private void fail(SoundField field,long epoch,Throwable error){
        active.remove(field);playingCount=active.size();
        try{field.releaseVoices(System.nanoTime());}catch(Exception|LinkageError ignored){}
        field.audioFailure(epoch,error);
    }
    private void releaseContext(){
        if(context!=0){alcMakeContextCurrent(0);alcDestroyContext(context);context=0;}
        if(device!=0){alcCloseDevice(device);device=0;}
    }
    @Override public void close(){
        if(closed)return;closed=true;catalogClock.shutdownNow();
        try{
            clock.submit(()->{
                for(var entry:new ArrayList<>(active.entrySet()))remove(entry.getKey(),entry.getValue(),"Listening stopped");
                releaseContext();
            }).get(10,TimeUnit.SECONDS);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(ExecutionException|TimeoutException ignored){}
        finally{clock.shutdownNow();telemetry.shutdown();try{if(!telemetry.awaitTermination(10,TimeUnit.SECONDS))telemetry.shutdownNow();}catch(InterruptedException ex){telemetry.shutdownNow();Thread.currentThread().interrupt();}}
    }
}
