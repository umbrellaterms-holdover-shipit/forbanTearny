package chatterbox;

import java.io.*;
import java.util.*;
import java.util.function.LongSupplier;
import static chatterbox.Json.*;
import static chatterbox.ApiRequests.*;

/** Lossy visual projection. Sampling never advances the simulation or admits work. */
final class SpatialFrames {
    static final long PERIOD=250_000_000L;
    static final int RETAINED=8,MAX_PAGE=200;
    record Frame(long id,SpatialAnts.Snapshot snapshot){}
    private final String epoch;
    private final LongSupplier clock;
    private final ArrayDeque<Frame> frames=new ArrayDeque<>();
    private long serial,lastCapture;
    SpatialFrames(String epoch){this(epoch,System::nanoTime);}
    SpatialFrames(String epoch,LongSupplier clock){this.epoch=epoch;this.clock=clock;}
    synchronized Frame latest(SpatialAnts spatial)throws IOException{
        long now=clock.getAsLong();Frame old=frames.peekLast();
        if(old!=null&&now-lastCapture<PERIOD)return old;
        // Only immutable snapshot data is retained; never hold the spatial monitor while encoding.
        spatial.refreshGraph();var snapshot=spatial.snapshot();lastCapture=now;
        if(old!=null&&same(old.snapshot(),snapshot))return old;
        var frame=new Frame(++serial,snapshot);frames.addLast(frame);
        while(frames.size()>RETAINED)frames.removeFirst();return frame;
    }
    private static boolean same(SpatialAnts.Snapshot a,SpatialAnts.Snapshot b){
        return a.generation()==b.generation()&&a.ticks()==b.ticks()&&a.walking()==b.walking()&&a.busy()==b.busy()&&
            a.count()==b.count()&&a.visits()==b.visits()&&a.encounters()==b.encounters()&&a.decisions()==b.decisions()&&
            a.sampleReady()==b.sampleReady()&&a.failed()==b.failed()&&a.forces()==b.forces()&&a.automatic()==b.automatic()&&
            a.speed()==b.speed()&&a.intervalSeconds()==b.intervalSeconds()&&Objects.equals(a.markers(),b.markers());
    }
    private static Problem expired(){return new Problem(409,"visual_resnapshot_required","Visual frame expired; fetch latest telemetry and a fresh graph snapshot");}
    private void requireEpoch(String value)throws Problem{if(!epoch.equals(value))throw expired();}
    synchronized Frame frame(String requested,long id)throws Problem{
        requireEpoch(requested);
        for(var f:frames)if(f.id()==id)return f;
        throw expired();
    }
    private static double round(double v){return Math.rint(v*10)/10;}
    private static List<Object> marker(AntColony.Marker m){
        // Compact positional data only. No document text, trails or repeated note path strings.
        return arr(m.ant(),round(m.point().x()),round(m.point().y()),round(m.angle()),m.action());
    }
    synchronized Map<String,Object> telemetry(SpatialAnts spatial,String requested,long after)throws IOException{
        if(!requested.isBlank())requireEpoch(requested);
        Frame f=latest(spatial);var s=f.snapshot();
        if(after>f.id())throw expired();
        var result=obj("epoch",epoch,"frame",f.id(),"generation",s.generation(),"ticks",s.ticks(),"period_ms",250,
            "unchanged",after==f.id(),"walking",s.walking(),"forces",s.forces(),"busy",s.busy(),"count",s.count(),
            "visits",s.visits(),"encounters",s.encounters(),"decisions",s.decisions(),"sample_ready",s.sampleReady(),
            "failed",s.failed(),"automatic",s.automatic(),"speed",s.speed());
        if(after!=f.id())result.put("markers",s.markers().stream().map(SpatialFrames::marker).toList());
        return result;
    }
    private static Map<String,Object> node(DocumentGraph.Box b){
        return obj("path",b.doc().path(),"title",b.doc().title(),"characters",b.doc().length(),
                "x",b.x(),"y",b.y(),"width",b.width(),"height",b.height(),
                "words",b.doc().words().stream().map(w->obj("text",w.text(),"count",w.count())).toList());
    }
    private static List<Object> edgeKey(DocumentGraph.Edge e){return arr(e.from(),e.to(),e.offset());}
    private static Map<String,Object> edge(DocumentGraph.Wire w){
        return obj("key",edgeKey(w.edge()),"from",w.edge().from(),"to",w.edge().to(),"offset",w.edge().offset(),
                "sx",w.sx(),"sy",w.sy(),"tx",w.tx(),"ty",w.ty(),"right",w.right(),"top",w.top());
    }
    private static Map<String,Object> page(List<?> items,int offset,int limit){
        int start=Math.min(offset,items.size()),end=(int)Math.min(items.size(),(long)start+limit);
        return obj("items",items.subList(start,end),"total",items.size(),"next_offset",end<items.size()?end:null);
    }
    Map<String,Object> graph(String requested,long frameId,String part,int offset,int limit)throws IOException{
        Frame f=frame(requested,frameId);var layout=f.snapshot().layout();
        Map<String,Object> result;
        if(part.equals("nodes")){
            result=page(layout.boxes(),offset,limit);
            result.put("items",list(result.get("items")).stream().map(o->node((DocumentGraph.Box)o)).toList());
        }else if(part.equals("edges")){
            result=page(layout.wires(),offset,limit);
            result.put("items",list(result.get("items")).stream().map(o->edge((DocumentGraph.Wire)o)).toList());
        }else throw new Problem(400,"invalid_request","Graph part must be nodes or edges");
        result.put("epoch",epoch);result.put("frame",frameId);result.put("generation",f.snapshot().generation());
        result.put("width",layout.width());result.put("height",layout.height());return result;
    }
    private static <K,V> Map<K,V> index(List<V> entries,java.util.function.Function<V,K> key){
        var out=new LinkedHashMap<K,V>();for(V v:entries)out.put(key.apply(v),v);return out;
    }
    /** Fixed pair of retained frames; every page is deterministic. */
    Map<String,Object> delta(String requested,long from,long to,String part,int offset,int limit)throws IOException{
        Frame a,b;
        synchronized(this){a=frame(requested,from);b=frame(requested,to);}
        if(from>to)throw new Problem(400,"invalid_request","Reversed frame range");
        var prior=a.snapshot().layout();var next=b.snapshot().layout();
        var changes=new ArrayList<Object>();
        if(a.snapshot().generation()!=b.snapshot().generation()){
            if(part.equals("nodes")){
                var old=index(prior.boxes(),x->x.doc().path());var current=index(next.boxes(),x->x.doc().path());
                for(String id:old.keySet())if(!current.containsKey(id))changes.add(obj("op","remove","path",id));
                for(var e:current.entrySet()){
                    var before=old.get(e.getKey());var now=e.getValue();
                    if(Objects.equals(before,now))continue;
                    if(before!=null&&before.doc().equals(now.doc())){
                        // A geometry-only move does not resend title, length or word cloud.
                        changes.add(obj("op","position","path",e.getKey(),"x",now.x(),"y",now.y(),"width",now.width(),"height",now.height()));
                    }else changes.add(obj("op","upsert","node",node(now)));
                }
            }else if(part.equals("edges")){
                var old=index(prior.wires(),DocumentGraph.Wire::edge);var current=index(next.wires(),DocumentGraph.Wire::edge);
                for(var id:old.keySet())if(!current.containsKey(id))changes.add(obj("op","remove","key",edgeKey(id)));
                for(var e:current.entrySet())if(!Objects.equals(old.get(e.getKey()),e.getValue()))changes.add(obj("op","upsert","edge",edge(e.getValue())));
            }else throw new Problem(400,"invalid_request","Graph part must be nodes or edges");
        }else if(!Set.of("nodes","edges").contains(part))throw new Problem(400,"invalid_request","Graph part must be nodes or edges");
        var result=page(changes,offset,limit);result.put("epoch",epoch);result.put("from",from);result.put("to",to);
        result.put("generation",b.snapshot().generation());result.put("width",next.width());result.put("height",next.height());return result;
    }
}
