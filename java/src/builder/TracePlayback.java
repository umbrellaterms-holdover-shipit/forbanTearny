package builder;

import java.util.*;

/** Immutable bounded capture. Replay follows receiver observation time, not a fabricated call sequence. */
public record TracePlayback(List<TraceModel.Event> events,long evicted,long gaps,long discarded){
    public TracePlayback{events=List.copyOf(events);}
    public long start(){return events.isEmpty()?0:events.get(0).observedNanos();}
    public long duration(){return events.isEmpty()?0:Math.max(0,events.get(events.size()-1).observedNanos()-start());}
    public int indexAt(long elapsed){
        int lo=0,hi=events.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(events.get(mid).observedNanos()-start()<=elapsed)lo=mid+1;else hi=mid;}
        return lo;
    }
    public Frame frame(int count){
        int n=Math.max(0,Math.min(count,events.size()));
        LinkedHashMap<String,TraceModel.Reading> readings=new LinkedHashMap<>();
        LinkedHashMap<String,TraceModel.Timing> timing=new LinkedHashMap<>();
        for(int i=0;i<n;i++){
            var e=events.get(i);readings.put(e.reading().id(),e.reading());
            if(e.reading().kind()==PortTrace.Kind.COMPLETED)timing.put(e.reading().id(),new TraceModel.Timing(e.durationNanos(),e.maxDurationNanos()));
        }
        return new Frame(Map.copyOf(readings),Map.copyOf(timing),n==0?start():events.get(n-1).observedNanos(),n);
    }
    public record Frame(Map<String,TraceModel.Reading> readings,Map<String,TraceModel.Timing> timing,long now,int count){}
}
