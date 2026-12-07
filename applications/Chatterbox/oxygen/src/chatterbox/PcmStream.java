package chatterbox;

import java.nio.*;
import java.security.*;
import java.util.*;

/** In-process reference stream protocol. The eventual TLS host must supply the authenticated
 * principal and monotonic time, never take them from the request body. No network listener here. */
final class PcmStream implements AutoCloseable {
    static final int RATE=24000, FRAMES=480, SAMPLES=960, BLOCK_MS=20, HEADER=12;
    static final int FRAME_BYTES=HEADER+SAMPLES*2, WINDOW=4, PREFILL=2;
    static final long MAX_LIFETIME_MS=3_600_000, MAX_IDLE_MS=15_000;
    static final long MAX_BYTES=FRAME_BYTES*180_000L;
    private static final int MAGIC=0x4f504301; // OPC, version 1
    record Frame(long sequence,short[] pcm){
        Frame{
            if(sequence<0||sequence==Long.MAX_VALUE||pcm.length!=SAMPLES)throw new IllegalArgumentException("Invalid PCM frame");
            pcm=pcm.clone();
        }
        @Override public short[] pcm(){return pcm.clone();}
    }
    interface Source extends AutoCloseable {
        Frame tick();
        default void move(double x,double y,double speed){throw new UnsupportedOperationException("Movement unavailable");}
        default void filter(String scope,String query,String folder,Set<String> ids){throw new UnsupportedOperationException("Filter unavailable");}
        @Override void close();
    }
    record Opened(PcmStream stream,String token){}
    record Stats(long bytes,long frames,long throttled,boolean closed){}
    private final String principal;
    private final byte[] keyHash;
    private final long expiry,budget;
    private final Source source;
    private long lastSeen,lastTick,bytes,frames,throttled,lastControl=-1,lastControlAt=-BLOCK_MS;
    private boolean closed;
    private PcmStream(String principal,byte[] key,long now,long lifetime,long budget,Source source){
        this.principal=principal;keyHash=hash(key);expiry=now+lifetime;this.budget=budget;
        this.source=source;lastSeen=now;lastTick=now-BLOCK_MS;
    }
    static Opened open(String principal,long now,long lifetime,long budget,Source source){
        Objects.requireNonNull(source);
        if(principal==null||principal.isBlank()||principal.length()>256||now<0||now>Long.MAX_VALUE-MAX_LIFETIME_MS
            ||lifetime<1||lifetime>MAX_LIFETIME_MS||budget<FRAME_BYTES||budget>MAX_BYTES)
            throw new IllegalArgumentException("Invalid stream admission");
        byte[] key=new byte[32];new SecureRandom().nextBytes(key);
        return new Opened(new PcmStream(principal,key,now,lifetime,budget,source),Base64.getUrlEncoder().withoutPadding().encodeToString(key));
    }
    private static byte[] hash(byte[] bytes){
        try{return MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private void authorize(String caller,String token,long now){
        if(!principal.equals(caller)||token==null||token.length()!=43)throw new SecurityException("Stream authorization failed");
        byte[] key;
        try{key=Base64.getUrlDecoder().decode(token);}catch(IllegalArgumentException e){throw new SecurityException("Stream authorization failed");}
        if(key.length!=32||!Base64.getUrlEncoder().withoutPadding().encodeToString(key).equals(token)
            ||!MessageDigest.isEqual(keyHash,hash(key)))throw new SecurityException("Stream authorization failed");
        expire(now);
        if(closed)throw new IllegalStateException("Stream closed");
        if(now<lastSeen)throw new IllegalArgumentException("Clock regressed");
        lastSeen=now;
    }
    /** Host calls even if the client vanishes. Invalid credentials never refresh idle time. */
    synchronized void expire(long now){
        if(now>=expiry||now>=lastSeen&&now-lastSeen>=MAX_IDLE_MS)close();
    }
    /** Request at most one block every 20 ms; no catch-up bursts or implicit synth/fetch. */
    synchronized byte[] next(String caller,String token,long now){
        authorize(caller,token,now);
        if(now-lastTick<BLOCK_MS){throttled++;return null;}
        if(budget-bytes<FRAME_BYTES){close();throw new IllegalStateException("Stream byte budget exhausted");}
        lastTick=now;
        Frame frame;
        try{frame=source.tick();}catch(RuntimeException e){close();throw e;}
        if(frame==null)return null;
        byte[] wire=encode(frame);bytes+=wire.length;frames++;
        if(budget-bytes<FRAME_BYTES)close();
        return wire;
    }
    private boolean control(String caller,String token,long now,long sequence){
        authorize(caller,token,now);
        if(sequence<0||sequence<=lastControl)throw new IllegalArgumentException("Stale control sequence");
        if(now-lastControlAt<BLOCK_MS)return false;
        return true;
    }
    synchronized boolean move(String caller,String token,long now,long sequence,double x,double y,double speed){
        if(!control(caller,token,now,sequence))return false;
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(speed)||Math.abs(x)>1||Math.abs(y)>1||speed<0||speed>20)
            throw new IllegalArgumentException("Invalid movement");
        source.move(x,y,speed);lastControl=sequence;lastControlAt=now;return true;
    }
    synchronized boolean filter(String caller,String token,long now,long sequence,String scope,String query,String folder,Set<String> ids){
        if(!control(caller,token,now,sequence))return false;
        if(scope==null||scope.length()>128||query==null||query.length()>1024||folder==null||folder.length()>1024
            ||ids==null||ids.size()>256||ids.stream().anyMatch(id->id==null||id.length()>128))
            throw new IllegalArgumentException("Invalid filter");
        source.filter(scope,query,folder,Set.copyOf(ids));lastControl=sequence;lastControlAt=now;return true;
    }
    synchronized void cancel(String caller,String token,long now){authorize(caller,token,now);close();}
    synchronized Stats stats(){return new Stats(bytes,frames,throttled,closed);}
    @Override public synchronized void close(){if(!closed){closed=true;source.close();}}
    static byte[] encode(Frame frame){
        var out=ByteBuffer.allocate(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(MAGIC).putLong(frame.sequence());
        for(short v:frame.pcm)out.putShort(v);
        return out.array();
    }
    static Frame decode(byte[] wire){
        if(wire==null||wire.length!=FRAME_BYTES)throw new IllegalArgumentException("Invalid packet size");
        var in=ByteBuffer.wrap(wire).order(ByteOrder.LITTLE_ENDIAN);
        if(in.getInt()!=MAGIC)throw new IllegalArgumentException("Unknown stream protocol");
        long seq=in.getLong();short[] pcm=new short[SAMPLES];
        for(int i=0;i<pcm.length;i++)pcm[i]=in.getShort();
        return new Frame(seq,pcm);
    }
    /** Bounded client playout buffer. Explicit reset after reconnect; no unbounded catch-up.
     * Network integrity and confidentiality must be supplied by the authenticated TLS channel. */
    static final class Jitter {
        record State(int queued,long underruns,long late,long duplicates,long skipped){}
        private final TreeMap<Long,Frame> pending=new TreeMap<>();
        private long expected=-1,underruns,late,duplicates,skipped;
        private boolean started;
        synchronized void offer(byte[] wire){
            var f=decode(wire);long seq=f.sequence();
            if(expected<0)expected=seq;
            if(!started&&seq<expected&&expected-seq<WINDOW&&pending.lastKey()-seq<WINDOW)expected=seq;
            if(seq<expected){late++;return;}
            if(pending.containsKey(seq)){duplicates++;return;}
            if(seq-expected>=WINDOW){
                long next=seq-WINDOW+1;
                skipped+=next-expected;expected=next;
                pending.headMap(expected,false).clear();
            }
            pending.put(seq,f);
        }
        synchronized short[] play(){
            if(!started){if(pending.size()<PREFILL)return new short[SAMPLES];started=true;}
            var f=pending.remove(expected);
            if(expected<Long.MAX_VALUE)expected++;
            if(f==null){underruns++;return new short[SAMPLES];}
            return f.pcm();
        }
        synchronized void reset(){pending.clear();expected=-1;started=false;}
        synchronized State state(){return new State(pending.size(),underruns,late,duplicates,skipped);}
    }
}
