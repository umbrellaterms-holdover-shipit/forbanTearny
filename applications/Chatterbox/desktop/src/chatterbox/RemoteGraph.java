package chatterbox;

import java.io.*;
import java.util.*;
import static chatterbox.Json.*;

/** Client projection only: no local simulation or backend graph types. */
final class RemoteGraph {
    record Node(String path,String title,double x,double y,double width,double height){
        Node moved(Map<String,Object> row)throws IOException{return new Node(path,title,num(row,"x"),num(row,"y"),num(row,"width"),num(row,"height"));}
    }
    record Edge(String key,double sx,double sy,double tx,double ty){}
    record Marker(int id,double x,double y,double angle,String action){}
    record Frame(String epoch,long frame,long generation,Map<String,Node> nodes,Map<String,Edge> edges,List<Marker> markers,Map<String,Object> telemetry){
        Frame{nodes=Map.copyOf(nodes);edges=Map.copyOf(edges);markers=List.copyOf(markers);telemetry=Map.copyOf(telemetry);}
    }
    static double num(Map<String,Object> row,String key)throws IOException{
        if(!(row.get(key) instanceof Number value)||!Double.isFinite(value.doubleValue()))throw new IOException("Invalid graph coordinate");
        return value.doubleValue();
    }
    static long integer(Map<String,Object> row,String key)throws IOException{
        if(!(row.get(key) instanceof Number value)||value.longValue()<0||value.doubleValue()!=value.longValue())throw new IOException("Invalid graph cursor");
        return value.longValue();
    }
    static Node node(Map<String,Object> row)throws IOException{
        String path=s(row,"path");if(path.isBlank())throw new IOException("Missing node path");
        return new Node(path,s(row,"title",path),num(row,"x"),num(row,"y"),num(row,"width"),num(row,"height"));
    }
    static String key(Object value)throws IOException{
        var parts=list(value);if(parts.size()!=3||!(parts.get(0) instanceof String)||!(parts.get(1) instanceof String)||!(parts.get(2) instanceof Number))throw new IOException("Invalid edge key");
        return stringify(parts);
    }
    static Edge edge(Map<String,Object> row)throws IOException{return new Edge(key(row.get("key")),num(row,"sx"),num(row,"sy"),num(row,"tx"),num(row,"ty"));}
    static void applyNodes(Map<String,Node> target,List<Object> changes)throws IOException{
        for(Object raw:changes){var row=map(raw);switch(s(row,"op")){
            case "remove" -> {if(target.remove(s(row,"path"))==null)throw new IOException("Unknown removed node");}
            case "position" -> {String path=s(row,"path");var before=target.get(path);if(before==null)throw new IOException("Unknown moved node");target.put(path,before.moved(row));}
            case "upsert" -> {var node=node(map(row.get("node")));target.put(node.path(),node);}
            default -> throw new IOException("Unknown node delta");
        }}
    }
    static void applyEdges(Map<String,Edge> target,List<Object> changes)throws IOException{
        for(Object raw:changes){var row=map(raw);switch(s(row,"op")){
            case "remove" -> {if(target.remove(key(row.get("key")))==null)throw new IOException("Unknown removed edge");}
            case "upsert" -> {var edge=edge(map(row.get("edge")));target.put(edge.key(),edge);}
            default -> throw new IOException("Unknown edge delta");
        }}
    }
    private static List<Marker> markers(Map<String,Object> t)throws IOException{
        var out=new ArrayList<Marker>();
        for(Object raw:list(t.get("markers"))){
            var a=list(raw);if(a.size()!=5||!(a.get(0) instanceof Number id)||!(a.get(1) instanceof Number x)||!(a.get(2) instanceof Number y)||!(a.get(3) instanceof Number angle)||!(a.get(4) instanceof String action)
                ||!Double.isFinite(x.doubleValue())||!Double.isFinite(y.doubleValue())||!Double.isFinite(angle.doubleValue()))throw new IOException("Invalid ant marker");
            out.add(new Marker(id.intValue(),x.doubleValue(),y.doubleValue(),angle.doubleValue(),action));
        }
        return out;
    }
    private static List<Object> pages(OxygenClient c,String epoch,long from,long to,long generation,String part,boolean delta)throws IOException,InterruptedException{
        var out=new ArrayList<Object>();int offset=0,total=-1;
        while(true){
            var query=obj("epoch",epoch,"part",part,"offset",offset,"limit",200);
            if(delta){query.put("from",from);query.put("to",to);}else query.put("frame",to);
            var row=c.get(delta?"/v1/graph/delta":"/v1/graph/frame",query);
            if(!epoch.equals(s(row,"epoch"))||integer(row,delta?"to":"frame")!=to||integer(row,"generation")!=generation||delta&&integer(row,"from")!=from)
                throw new IOException("Graph page identity mismatch");
            int declared=n(row,"total",-1);if(declared<0||declared>200_000||total>=0&&total!=declared)throw new IOException("Graph exceeds preview limit or changed during paging");
            total=declared;var items=list(row.get("items"));if(items.size()>200||out.size()+items.size()>total)throw new IOException("Invalid graph page");
            out.addAll(items);Object next=row.get("next_offset");
            if(next==null){if(out.size()!=total)throw new IOException("Incomplete graph");return out;}
            if(!(next instanceof Number num)||num.intValue()!=out.size()||out.size()<=offset)throw new IOException("Invalid graph page cursor");
            offset=out.size();
        }
    }
    static Frame update(OxygenClient c,Frame previous)throws IOException,InterruptedException{
        try{return fetch(c,previous);}
        catch(OxygenClient.Failure ex){if(previous!=null&&ex.code.equals("visual_resnapshot_required"))return fetch(c,null);throw ex;}
    }
    private static Frame fetch(OxygenClient c,Frame previous)throws IOException,InterruptedException{
        var t=c.get("/v1/telemetry",previous==null?Map.of():Map.of("epoch",previous.epoch(),"after",previous.frame()));
        String epoch=s(t,"epoch");long frame=integer(t,"frame"),generation=integer(t,"generation");
        if(previous!=null&&(!previous.epoch().equals(epoch)||frame<previous.frame()||generation<previous.generation()))throw new IOException("Invalid visual sequence");
        if(b(t,"unchanged")){
            if(previous==null||frame!=previous.frame()||generation!=previous.generation())throw new IOException("Invalid unchanged frame");
            return previous;
        }
        var markers=markers(t);
        if(previous!=null&&frame==previous.frame())throw new IOException("Repeated changed visual frame");
        if(previous!=null&&generation==previous.generation())return new Frame(epoch,frame,generation,previous.nodes(),previous.edges(),markers,t);
        var nodes=new LinkedHashMap<String,Node>();var edges=new LinkedHashMap<String,Edge>();
        if(previous==null){
            for(Object raw:pages(c,epoch,0,frame,generation,"nodes",false)){var value=node(map(raw));if(nodes.put(value.path(),value)!=null)throw new IOException("Duplicate node");}
            for(Object raw:pages(c,epoch,0,frame,generation,"edges",false)){var value=edge(map(raw));if(edges.put(value.key(),value)!=null)throw new IOException("Duplicate edge");}
        }else{
            nodes.putAll(previous.nodes());edges.putAll(previous.edges());
            applyNodes(nodes,pages(c,epoch,previous.frame(),frame,generation,"nodes",true));
            applyEdges(edges,pages(c,epoch,previous.frame(),frame,generation,"edges",true));
        }
        return new Frame(epoch,frame,generation,nodes,edges,markers,t);
    }
}
