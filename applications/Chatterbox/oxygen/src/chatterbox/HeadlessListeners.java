package chatterbox;

import java.io.IOException;
import java.util.*;
import static chatterbox.Json.obj;

/** Reference PCM field host. Explicit ticks, verified cache only, no transport or provider.
 * One instance belongs to one trusted vault/cache scope. Handles are not network credentials. */
final class HeadlessListeners {
    static final int MAX_LISTENERS=100, MAX_SOURCES=256, QUEUE_BLOCKS=4;
    static final long MAX_DECODED_BYTES=64L*1024*1024;
    static final int BLOCK_SAMPLES=VoiceMixer.BLOCK_FRAMES*2;
    static final double POSITION_LIMIT=1_000_000;
    record Source(String id,String question,String note,boolean enabled,VoiceArtifact artifact){
        Source{
            if(id==null||id.isBlank()||id.length()>128||question==null||question.length()>8192
                ||note==null||note.length()>2048)throw new IllegalArgumentException("Invalid catalog source");
            Objects.requireNonNull(artifact);
            if(!PortableHost.sha256(question).equals(artifact.textHash()))
                throw new IllegalArgumentException("Artifact text does not match source");
        }
        Map<String,Object> row(){return obj("id",id,"question",question,"note",note,"enabled",enabled);}
    }
    private record Ready(Source source,VoiceMixer.Clip clip){}
    static final class Handle {
        private final String id;
        private Handle(String id){this.id=id;}
    }
    record Packet(long sequence,short[] pcm){}
    record State(FieldGeometry.Position position,int eligible,int voices,int queued,long dropped,long renderedFrames){}
    record Resources(int listeners,int catalogReady,int unavailable,long decodedBytes,long queueBytes){}
    private static final class Session {
        final Handle handle;
        final long seed;
        final VoiceMixer mixer=new VoiceMixer();
        final Map<FieldGeometry.Cell,String> selected=new LinkedHashMap<>();
        final short[][] queue=new short[QUEUE_BLOCKS][BLOCK_SAMPLES];
        final long[] sequences=new long[QUEUE_BLOCKS];
        int first,size;
        long sequence,dropped;
        List<Ready> eligible;
        FieldGeometry.Position position=new FieldGeometry.Position(0,0);
        FieldGeometry.Vector movement=new FieldGeometry.Vector(0,0);
        double speed=FieldGeometry.SPEED;
        Session(Handle handle,long seed,List<Ready> eligible){
            this.handle=handle;this.seed=seed;this.eligible=eligible;
        }
    }
    private final List<Ready> catalog;
    private final long decodedBytes;
    private final int unavailable;
    private final int limit;
    private final Map<String,Session> listeners=new LinkedHashMap<>();

    /** Acquire immutable clips once from the existing exact, verified cache.
     * No missing rendition substitution, synthesis, disk work on a render tick or network. */
    HeadlessListeners(VoiceCache cache,List<Source> sources,int listenerLimit)throws IOException{
        Objects.requireNonNull(cache);
        if(sources.size()>MAX_SOURCES||listenerLimit<1||listenerLimit>MAX_LISTENERS)
            throw new IllegalArgumentException("Invalid listener host limits");
        limit=listenerLimit;
        var ids=new HashSet<String>();
        for(Source source:sources)if(!ids.add(source.id()))throw new IllegalArgumentException("Duplicate source id");
        var clips=new HashMap<String,VoiceMixer.Clip>();
        var ready=new ArrayList<Ready>();
        long used=0;
        int missing=0;
        for(Source source:sources){
            if(!source.enabled())continue;
            var a=source.artifact();
            var clip=clips.get(a.id());
            if(clip==null){
                long frames=Math.round(a.frames()*(double)VoiceMixer.RATE/a.rate());
                long bytes=frames*Float.BYTES;
                if(frames<1||frames>VoiceMixer.MAX_CLIP_FRAMES||bytes>VoiceMixer.MAX_SAMPLE_BYTES
                    ||bytes>MAX_DECODED_BYTES-used){missing++;continue;}
                byte[] wav=cache.get(a);
                if(wav==null){missing++;continue;}
                clip=VoiceMixer.decode(a,wav);
                clips.put(a.id(),clip);
                used+=clip.frames()*Float.BYTES;
            }
            ready.add(new Ready(source,clip));
        }
        catalog=List.copyOf(ready);decodedBytes=used;unavailable=missing;
    }
    private List<Ready> eligible(FieldFilter filter){
        Objects.requireNonNull(filter);
        if(filter.query().length()>1024||filter.folder().length()>1024||filter.ids().size()>MAX_SOURCES
            ||filter.ids().stream().anyMatch(id->id.length()>128))
            throw new IllegalArgumentException("Oversized field filter");
        return catalog.stream().filter(r->filter.matches(r.source().row())).toList();
    }
    synchronized Handle open(String id,long seed,FieldFilter filter){
        if(id==null||id.isBlank()||id.length()>128)throw new IllegalArgumentException("Invalid listener id");
        if(listeners.containsKey(id)||listeners.size()>=limit)throw new IllegalStateException("Listener not admitted");
        var handle=new Handle(id);
        listeners.put(id,new Session(handle,seed,eligible(filter)));
        return handle;
    }
    private Session session(Handle handle){
        Objects.requireNonNull(handle);
        var s=listeners.get(handle.id);
        if(s==null||s.handle!=handle)throw new IllegalStateException("Listener closed or unknown");
        return s;
    }
    synchronized void move(Handle handle,double x,double y,double speed){
        var s=session(handle);
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(speed)||Math.abs(x)>1||Math.abs(y)>1)
            throw new IllegalArgumentException("Invalid movement");
        double norm=Math.max(1,Math.hypot(x,y));
        s.movement=new FieldGeometry.Vector(x/norm,y/norm);s.speed=FieldGeometry.clampSpeed(speed);
    }
    private static void discard(Session s){s.dropped+=s.size;s.first=0;s.size=0;}
    synchronized void filter(Handle handle,FieldFilter filter){
        var s=session(handle);
        s.eligible=eligible(filter);
        s.mixer.clear();s.selected.clear();discard(s);
    }
    synchronized void cancel(Handle handle){
        var s=session(handle);
        s.mixer.clear();s.selected.clear();discard(s);listeners.remove(handle.id);
    }
    synchronized State state(Handle handle){
        var s=session(handle);var stats=s.mixer.stats();
        return new State(s.position,s.eligible.size(),stats.voices(),s.size,s.dropped,stats.renderedFrames());
    }
    synchronized Resources resources(){
        return new Resources(listeners.size(),catalog.size(),unavailable,decodedBytes,
            (long)listeners.size()*QUEUE_BLOCKS*BLOCK_SAMPLES*Short.BYTES);
    }
    private static double bound(double v){return Math.max(-POSITION_LIMIT,Math.min(POSITION_LIMIT,v));}
    private static String voiceId(FieldGeometry.Cell cell){return cell.x()+":"+cell.y();}
    private static void render(Session s){
        var p=FieldGeometry.advance(s.position,s.movement,s.speed,VoiceMixer.BLOCK_FRAMES/(double)VoiceMixer.RATE);
        s.position=new FieldGeometry.Position(bound(p.x()),bound(p.y()));
        var nearby=FieldGeometry.nearby(s.position,FieldGeometry.HEAR_RADIUS,s.seed);
        var wanted=new LinkedHashMap<FieldGeometry.Cell,FieldGeometry.Spot>();
        if(!s.eligible.isEmpty())for(var spot:nearby){
            if(wanted.size()>=VoiceMixer.MAX_VOICES)break;
            wanted.put(spot.cell(),spot);
        }
        for(var it=s.selected.entrySet().iterator();it.hasNext();){
            var previous=it.next();
            if(!wanted.containsKey(previous.getKey())){
                s.mixer.stop("field",previous.getValue());it.remove();
            }
        }
        for(var spot:wanted.values()){
            double dx=spot.x()-s.position.x(),dy=spot.y()-s.position.y();
            double gain=PortablePcm.gain(Math.hypot(dx,dy)),pan=PortablePcm.pan(dx,dy);
            var existing=s.selected.get(spot.cell());
            if(existing!=null){
                // Finished clips stay silent until the cell leaves and is encountered again.
                s.mixer.update("field",existing,gain,pan);continue;
            }
            var clip=s.eligible.get(FieldGeometry.questionIndex(spot.cell(),s.seed,s.eligible.size())).clip();
            String voice=voiceId(spot.cell());
            if(s.mixer.start("field",voice,clip,gain,pan))s.selected.put(spot.cell(),voice);
        }
        // Bounded live queue: keep the freshest audio, and account for every lost block.
        if(s.size==QUEUE_BLOCKS){s.first=(s.first+1)%QUEUE_BLOCKS;s.size--;s.dropped++;}
        int slot=(s.first+s.size)%QUEUE_BLOCKS;
        s.mixer.render(s.queue[slot],VoiceMixer.BLOCK_FRAMES);
        s.sequences[slot]=s.sequence++;s.size++;
    }
    synchronized void tick(Handle handle){render(session(handle));}
    synchronized void tickAll(){for(var s:listeners.values())render(s);}
    synchronized Packet poll(Handle handle){
        var s=session(handle);
        if(s.size==0)return null;
        int slot=s.first;
        var packet=new Packet(s.sequences[slot],s.queue[slot].clone());
        s.first=(s.first+1)%QUEUE_BLOCKS;s.size--;return packet;
    }
}
