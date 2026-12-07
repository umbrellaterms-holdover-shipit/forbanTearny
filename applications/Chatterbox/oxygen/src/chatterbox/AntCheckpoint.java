package chatterbox;

import java.io.*;
import java.util.*;
import static chatterbox.Json.*;

/** Versioned mechanical state; no Java serialization, no pending model replay. */
final class AntCheckpoint {
    private AntCheckpoint(){}
    private static long whole(Map<String,Object> row,String key)throws IOException{
        Object x=row.get(key);if(!(x instanceof Number value)||!Double.isFinite(value.doubleValue())||value.doubleValue()!=value.longValue()||value.longValue()<0)
            throw new IOException("Invalid ant checkpoint: "+key);
        return value.longValue();
    }
    private static double finite(Map<String,Object> row,String key,double min,double max)throws IOException{
        Object x=row.get(key);if(!(x instanceof Number value)||!Double.isFinite(value.doubleValue())||value.doubleValue()<min||value.doubleValue()>max)
            throw new IOException("Invalid ant checkpoint: "+key);
        return value.doubleValue();
    }
    static Map<String,Object> encode(AntColony colony,Map<String,String> fingerprints){
        var ants=arr();var relevant=new TreeSet<String>();
        for(var a:colony.ants){
            relevant.add(a.note);var visits=arr();
            for(var v:a.history){relevant.add(v.note());visits.add(obj("note",v.note(),"start",v.start(),"end",v.end(),"action",v.action(),"target",v.target()));}
            Object route=null;
            if(a.route!=null){var r=a.route;var e=r.edge();relevant.add(r.target());
                route=obj("target",r.target(),"reverse",r.reverse(),"exit",r.exit(),"action",r.action(),
                    "edge",e==null?null:obj("from",e.from(),"to",e.to(),"offset",e.offset()));
            }
            ants.add(obj("genome",a.genome==null?null:a.genome.snapshot(),"id",a.id,"random",a.random.checkpoint(),"note",a.note,"fraction",a.fraction,"entry_x",a.entryX,
                "progress",a.progress,"traveling",a.traveling,"route",route,"visits",a.visits,"submitted",a.submitted,
                "encounters",a.encounters,"cooldown",a.encounterCooldown,"history",visits,"observed",new ArrayList<>(a.observed)));
        }
        var revisions=obj();for(String id:relevant)if(fingerprints.containsKey(id))revisions.put(id,fingerprints.get(id));
        return obj("version",1,"count",colony.count,"random",colony.random.checkpoint(),"next_sample",colony.nextSample,
                "decisions",colony.decisions,"ants",ants,"revisions",revisions);
    }
    static AntColony decode(Map<String,Object> data,DocumentGraph.Layout layout,Map<String,String> current)throws IOException{
        if(n(data,"version",0)!=1)throw new IOException("Unsupported ant checkpoint");
        int count=n(data,"count",0);if(count<1||count>AntColony.MAX_COUNT)throw new IOException("Invalid ant count");
        var colony=new AntColony(0);colony.count=count;colony.geometry=new AntColony.Geometry(layout);
        colony.random.restore(whole(data,"random"));colony.decisions=whole(data,"decisions");
        var revisions=map(data.get("revisions"));var rows=list(data.get("ants"));
        if(rows.size()>count)throw new IOException("Too many ants in checkpoint");
        if(layout.boxes().isEmpty())return colony;
        var fallback=layout.boxes().get(0).doc().path();
        for(Object raw:rows){
            var row=map(raw);int id=n(row,"id",0);
            if(id!=colony.ants.size()+1)throw new IOException("Invalid ant identity sequence");
            String note=s(row,"note");boolean valid=current.containsKey(note)&&Objects.equals(current.get(note),revisions.get(note))&&colony.geometry.boxes.containsKey(note);
            var a=new AntColony.Ant(id,0,valid?note:fallback,valid?finite(row,"fraction",0,1):0);
            if(row.get("genome")!=null)a.genome=AgentGenomes.snapshot(row.get("genome"));
            a.random.restore(whole(row,"random"));a.entryX=valid?finite(row,"entry_x",0,1):.5;
            a.visits=whole(row,"visits");a.submitted=whole(row,"submitted");a.encounters=whole(row,"encounters");
            if(a.submitted>a.visits)throw new IOException("Invalid submitted sample");
            a.encounterCooldown=finite(row,"cooldown",0,1e12);
            for(Object item:list(row.get("history"))){
                var v=map(item);String path=s(v,"note");
                if(current.containsKey(path)&&Objects.equals(current.get(path),revisions.get(path))&&colony.geometry.boxes.containsKey(path))
                    a.history.add(new AntColony.Visit(path,finite(v,"start",0,1),finite(v,"end",0,1),s(v,"action"),s(v,"target")));
            }
            while(a.history.size()>AntColony.HISTORY)a.history.removeFirst();
            for(Object item:list(row.get("observed")))if(item instanceof String path&&colony.geometry.boxes.containsKey(path))a.observed.add(path);
            while(a.observed.size()>12)a.observed.removeFirst();
            if(valid&&row.get("route") instanceof Map<?,?>){
                var r=map(row.get("route"));String target=s(r,"target");DocumentGraph.Edge edge=null;
                if(r.get("edge") instanceof Map<?,?>){var e=map(r.get("edge"));edge=new DocumentGraph.Edge(s(e,"from"),s(e,"to"),finite(e,"offset",0,1));}
                if(colony.geometry.boxes.containsKey(target)&&current.containsKey(target)&&Objects.equals(current.get(target),revisions.get(target))&&
                        (edge==null||colony.geometry.wires.containsKey(edge))){
                    a.route=new AntColony.Route(target,edge,b(r,"reverse"),finite(r,"exit",0,1),s(r,"action"));
                    a.progress=finite(row,"progress",0,1);a.traveling=b(row,"traveling");
                }
            }
            colony.ants.add(a);
        }
        colony.resize(count);
        colony.nextSample=colony.ants.isEmpty()?0:n(data,"next_sample",0)%colony.ants.size();
        if(colony.nextSample<0)throw new IOException("Invalid sample cursor");
        return colony;
    }
}
