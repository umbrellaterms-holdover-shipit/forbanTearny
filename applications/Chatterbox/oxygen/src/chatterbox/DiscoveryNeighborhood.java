package chatterbox;

import java.util.*;

/** A bounded, deterministic, bidirectional neighborhood of actual document links. */
final class DiscoveryNeighborhood {
    static final int DEFAULT_DEPTH=3, MAX_DEPTH=4, DEFAULT_FANOUT=6, MAX_NODES=48, MAX_EDGES=144;
    record Node(DocumentGraph.Doc doc,int depth){}
    record Link(String from,String to){}
    record Result(String root,List<Node> nodes,List<Link> edges,boolean truncated){}
    static final class Index {
        final Map<String,DocumentGraph.Doc> docs;
        final Map<String,Set<String>> outgoing=new HashMap<>(),incoming=new HashMap<>();
        Index(DocumentGraph.Data data){
            docs=data.docs();
            for(var edge:data.edges()){
                if(edge.from().equals(edge.to())||!docs.containsKey(edge.from())||!docs.containsKey(edge.to()))continue;
                outgoing.computeIfAbsent(edge.from(),k->new TreeSet<>()).add(edge.to());
                incoming.computeIfAbsent(edge.to(),k->new TreeSet<>()).add(edge.from());
            }
        }
        Set<String> out(String path){return outgoing.getOrDefault(path,Set.of());}
        Set<String> in(String path){return incoming.getOrDefault(path,Set.of());}
        Result around(String root,int depth,int fanout,int limit){
            depth=Math.max(0,Math.min(MAX_DEPTH,depth));fanout=Math.max(1,fanout);limit=Math.max(1,Math.min(MAX_NODES,limit));
            if(!docs.containsKey(root))return new Result(root,List.of(),List.of(),false);
            var seen=new LinkedHashMap<String,Integer>();seen.put(root,0);
            var queue=new ArrayDeque<String>();queue.add(root);
            boolean truncated=false;
            while(!queue.isEmpty()){
                String path=queue.remove();int level=seen.get(path);
                if(level>=depth)continue;
                // Alternate outgoing and incoming links so hubs cannot hide either direction.
                var a=out(path).iterator();var b=in(path).iterator();boolean outgoingTurn=true;
                int added=0;
                while(a.hasNext()||b.hasNext()){
                    boolean useOutgoing=a.hasNext()&&(outgoingTurn||!b.hasNext());
                    String next=useOutgoing?a.next():b.next();outgoingTurn=!useOutgoing;
                    if(seen.containsKey(next))continue;
                    if(added>=fanout||seen.size()>=limit){truncated=true;break;}
                    seen.put(next,level+1);queue.add(next);added++;
                }
            }
            var nodes=seen.entrySet().stream().map(e->new Node(docs.get(e.getKey()),e.getValue())).toList();
            var edges=new ArrayList<Link>();
            outer:for(String from:seen.keySet())for(String to:out(from))if(seen.containsKey(to)){
                if(edges.size()>=MAX_EDGES){truncated=true;break outer;}edges.add(new Link(from,to));
            }
            return new Result(root,nodes,List.copyOf(edges),truncated);
        }
    }
}
