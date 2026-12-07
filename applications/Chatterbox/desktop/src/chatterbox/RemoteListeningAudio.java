package chatterbox;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;
import static chatterbox.Json.*;

/** Bounded shared client-local WAV mixer. No Engine, vault path or inference. */
final class RemoteListeningAudio implements AutoCloseable {
    static final int VOICES=8;
    private final OxygenClient client;
    private final boolean cacheOnly;
    private final java.nio.file.Path cacheRoot=java.nio.file.Path.of(System.getProperty("user.home"),".chatterbox","remote-voices");
    private final Semaphore permits=new Semaphore(VOICES);
    private final ExecutorService workers=Executors.newFixedThreadPool(VOICES,r->{var t=new Thread(r,"remote-listen-voice");t.setDaemon(true);return t;});
    private final ExecutorService catalogWorker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"remote-listen-catalog");t.setDaemon(true);return t;});
    private VoiceCache cache;
    private String cacheScope="";
    private final Set<Voice> voices=ConcurrentHashMap.newKeySet();
    private boolean refreshing;
    private volatile boolean closed,stale=true;
    private volatile RemoteListeningData.Catalog catalog=new RemoteListeningData.Catalog(List.of(),0,false);
    private volatile String status="Refresh catalog to begin";
    RemoteListeningAudio(OxygenClient client){this.client=Objects.requireNonNull(client);cacheOnly=false;restore();}
    /** Explicit trusted previous scope: no client, no handshake, no network. */
    RemoteListeningAudio(String scope){
        if(!scope.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid offline scope");
        client=null;cacheOnly=true;cacheScope=scope;restore();
    }
    private void restore(){
        try{
            diskCache();
            var saved=new OfflineListenCatalog(cacheRoot,cacheScope).load();
            if(saved.isPresent()){
                var s=saved.get();
                catalog=new RemoteListeningData.Catalog(s.rows(),s.total(),s.truncated());
                status="Saved catalog (stale, cache only)";
            }
        }catch(IOException ex){status="Saved catalog unavailable";}
    }
    RemoteListeningData.Catalog catalog(){return catalog;}
    String status(){return status;}
    boolean cacheOnly(){return cacheOnly;}
    private void requireLocal(ExecutionPlacement.Capability capability,long memory)throws IOException{
        if(client!=null){client.requireLocalAudio(capability,memory);return;}
        Runtime vm=Runtime.getRuntime();
        AudioPlacement.requireLocal(ExecutionPlacement.profile(ExecutionPlacement.Preset.INDEPENDENT),capability,
            new ExecutionPlacement.Conditions(ExecutionPlacement.Link.DISCONNECTED,true,false,false,
                Math.max(0,vm.maxMemory()-vm.totalMemory()+vm.freeMemory())),memory);
    }
    boolean admitField(){
        try{
            requireLocal(ExecutionPlacement.Capability.FIELD,2L*1024*1024);
            requireLocal(ExecutionPlacement.Capability.MIX,32L*1024*1024);
            return true;
        }catch(IOException refused){status=refused.getMessage();return false;}
    }
    synchronized void refresh(){
        if(closed||refreshing||cacheOnly)return;
        if(!client.audioTransferConfigured()){status="Catalog refresh requires configured placement";return;}
        refreshing=true;status="Loading catalog…";
        try{catalogWorker.execute(()->{try{String scope=client.voiceScope();var next=RemoteListeningData.load(client);
            if(!scope.equals(client.voiceScope()))throw new IOException("Voice scope changed");
            boolean saved=true;try{new OfflineListenCatalog(cacheRoot,scope).save(next.rows(),next.total());}catch(IOException ex){saved=false;}
            if(!closed){catalog=next;stale=false;status=next.rows().size()+" enabled questions"+(next.truncated()?" (first "+next.rows().size()+" of "+next.total()+")":"")+(saved?"":" · offline snapshot not saved");}}
            catch(Exception ex){if(!closed){stale=true;status="Catalog refresh failed; saved/previous catalog (stale, cache only)";}}
            finally{synchronized(this){refreshing=false;}}});}
        catch(RejectedExecutionException ex){refreshing=false;}
    }
    private synchronized VoiceCache diskCache()throws IOException{
        String scope=cacheOnly?cacheScope:client.voiceScope();
        if(cache==null||!scope.equals(cacheScope)){
            long quota=Long.getLong("chatterbox.voiceCacheBytes",VoiceCache.DEFAULT_QUOTA);
            cache=new VoiceCache(cacheRoot.resolve(scope),quota);
            cacheScope=scope;
        }
        return cache;
    }
    /** Exact snapshot identity, not merely text similarity or the requested voice name. */
    static String bindingKey(Map<String,Object> row)throws IOException{
        return OfflineListenCatalog.bindingKey(row);
    }
    static byte[] acquireVoice(VoiceCache cache,OxygenClient client,Map<String,Object> row)throws Exception{
        String binding=bindingKey(row);
        byte[] hit=cache.getBound(binding,PortableHost.sha256(s(row,"question")));if(hit!=null)return hit;
        var meta=map(row.get("speech"));
        var artifact=client.voiceArtifact(meta,s(row,"question"));
        byte[] bytes=cache.acquire(artifact,true,()->client.audio(meta));
        cache.rememberBinding(binding,artifact);
        return bytes;
    }
    private byte[] audio(Map<String,Object> row,boolean explicitDownload)throws Exception{
        var meta=map(row.get("speech"));
        long size=n(meta,"bytes",0);
        if(size<44||size>VoiceArtifact.MAX_BYTES)throw new IOException("Unknown voice size");
        requireLocal(ExecutionPlacement.Capability.MIX,Math.max(32L*1024*1024,4L*size));
        if(!explicitDownload||cacheOnly||stale||!client.audioTransferConfigured())
            return OfflineListenCatalog.cached(diskCache(),row);
        return acquireVoice(diskCache(),client,row);
    }
    final class Voice {
        final Map<String,Object> row;volatile Thread runner;volatile double gain,pan;volatile boolean stop,finished;volatile String failure="";
        final boolean explicitDownload;
        Voice(Map<String,Object> row,double gain,double pan,boolean explicitDownload){this.row=row;this.gain=gain;this.pan=pan;this.explicitDownload=explicitDownload;}
        void update(double gain,double pan){this.gain=gain;this.pan=pan;}
        void stop(){stop=true;var thread=runner;if(thread!=null)thread.interrupt();}
        private void run(){
            Clip clip=null;runner=Thread.currentThread();
            try{
                if(stop||closed)return;byte[] bytes=audio(row,explicitDownload);if(stop||closed)return;
                try(var stream=AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes))){
                    clip=AudioSystem.getClip();clip.open(stream);
                }
                if(stop||closed)return;
                // Refuse to play if gain cannot be controlled, rather than emit full-volume audio.
                if(!clip.isControlSupported(FloatControl.Type.MASTER_GAIN))throw new IOException("Output has no gain control");
                var level=(FloatControl)clip.getControl(FloatControl.Type.MASTER_GAIN);
                FloatControl balance=clip.isControlSupported(FloatControl.Type.PAN)?(FloatControl)clip.getControl(FloatControl.Type.PAN):
                    clip.isControlSupported(FloatControl.Type.BALANCE)?(FloatControl)clip.getControl(FloatControl.Type.BALANCE):null;
                apply(level,balance);clip.start();
                long until=System.nanoTime()+TimeUnit.MICROSECONDS.toNanos(clip.getMicrosecondLength())+2_000_000_000L;
                while(!stop&&!closed&&System.nanoTime()<until&&clip.getFramePosition()<clip.getFrameLength()){
                    apply(level,balance);Thread.sleep(40);
                }
            }catch(Exception ex){if(!stop&&!closed)failure="Playback unavailable";}
            finally{if(clip!=null){try{clip.stop();clip.close();}catch(RuntimeException ignored){}}runner=null;finished=true;voices.remove(this);permits.release();}
        }
        private void apply(FloatControl level,FloatControl balance){
            float db=(float)(20*Math.log10(Math.max(.00001,gain)));
            level.setValue(Math.max(level.getMinimum(),Math.min(level.getMaximum(),db)));
            if(balance!=null)balance.setValue((float)Math.max(balance.getMinimum(),Math.min(balance.getMaximum(),pan)));
        }
    }
    synchronized Voice play(Map<String,Object> row,double gain,double pan){return play(row,gain,pan,false);}
    synchronized Voice play(Map<String,Object> row,double gain,double pan,boolean explicitDownload){
        if(closed||!admitField()||!permits.tryAcquire())return null;
        var voice=new Voice(row,gain,pan,explicitDownload);voices.add(voice);
        try{workers.execute(voice::run);return voice;}
        catch(RejectedExecutionException ex){voices.remove(voice);permits.release();return null;}
    }
    @Override public synchronized void close(){
        closed=true;for(var voice:voices)voice.stop();workers.shutdownNow();catalogWorker.shutdownNow();// Persistent verified cache intentionally survives disconnect.
    }
}
