package builder;

import java.util.*;

/** Bounded receiver for the trace protocol; owns no application payloads. */
public final class TraceModel {
    public record Reading(String id, PortTrace.Kind kind,long count,long nanos,long receivedNanos) {}
    public record Event(long sequence, Reading reading,long observedNanos,long durationNanos,long maxDurationNanos) {}
    public record Timing(long lastNanos,long maxNanos) {}
    private final String token;
    private final LinkedHashMap<String,Reading> readings=new LinkedHashMap<>();
    private final ArrayDeque<Event> history=new ArrayDeque<>();
    private final Map<String,Reading> previous=new HashMap<>();
    private final Map<String,Timing> timing=new HashMap<>();
    private long evicted;
    private long sequence, gaps, discarded;
    public TraceModel(String token){this.token=Objects.requireNonNull(token);}
    public synchronized boolean accept(String line) {
        if(line==null || !line.startsWith(PortTrace.PREFIX+" ")) return false;
        if(line.length()>512) { discarded++; return true; }
        String[] v=line.split(" ",-1);
        if((v.length!=7&&v.length!=9) || !token.equals(v[1])) { discarded++; return true; }
        try{
            long seq=Long.parseLong(v[2]), count=Long.parseLong(v[5]), nanos=Long.parseLong(v[6]);
            PortTrace.Kind kind=PortTrace.Kind.valueOf(v[4]);
            long duration=v.length==9?Long.parseLong(v[7]):-1,max=v.length==9?Long.parseLong(v[8]):-1;
            if(duration< -1||max<duration||max< -1||kind!=PortTrace.Kind.COMPLETED&&(duration!=-1||max!=-1))throw new IllegalArgumentException();
            if(seq<=sequence || count<0 || nanos<0 || !v[3].matches("[A-Za-z0-9_.:/-]{1,120}")) throw new IllegalArgumentException();
            Reading old=readings.get(v[3]);
            if(old==null && readings.size()>=2048 || old!=null && (old.kind()!=kind || count<old.count())) throw new IllegalArgumentException();
            gaps+=seq-sequence-1; sequence=seq;
            long observed=System.nanoTime();
            Reading next=new Reading(v[3],kind,count,nanos,count>0 && (old==null || count>old.count())?observed:old==null?0:old.receivedNanos());
            if(old!=null && next.count()>old.count())previous.put(v[3],old);
            readings.put(v[3],next);
            if(history.size()==4096) {history.removeFirst();evicted++;}
            if(kind==PortTrace.Kind.COMPLETED)timing.put(v[3],new Timing(duration,max));
            history.addLast(new Event(seq,next,observed,duration,max));
        }catch(IllegalArgumentException e){discarded++;}
        return true;
    }
    public record PortDetail(Reading reading,double approximateRate) {}
    public synchronized Map<String,PortDetail> details(){
        Map<String,PortDetail> out=new LinkedHashMap<>();
        for(var entry:readings.entrySet()){
            Reading r=entry.getValue(),old=previous.get(entry.getKey());
            double rate=old==null||old.count()==0||r.nanos()<=old.nanos()?Double.NaN:
                (r.count()-old.count())*1_000_000_000.0/(r.nanos()-old.nanos());
            out.put(entry.getKey(),new PortDetail(r,rate));
        }
        return Collections.unmodifiableMap(out);
    }
    public synchronized Map<String,Timing> timing(){return Map.copyOf(timing);}
    public synchronized TracePlayback capture(){return new TracePlayback(List.copyOf(history),evicted,gaps,discarded);}
    public synchronized long evicted(){return evicted;}
    public synchronized Map<String,Reading> readings(){return Map.copyOf(readings);}
    public synchronized List<Event> history(){return List.copyOf(history);}
    public synchronized long gaps(){return gaps;}
    public synchronized long discarded(){return discarded;}
}
