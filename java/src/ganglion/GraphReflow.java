package ganglion;

import java.util.*;

/** Randomized layered layout. Only ordinary forward data dependencies impose rank.
 * Delay inputs are feedback edges; function and learning cables are soft spatial hints.
 * The engine's node order, identity, dimensions and every non-position property are preserved. */
final class GraphReflow {
    record Result(List<Engine.Node> nodes,int columns,String style){}
    record Link(String from,String to,double weight){}
    static Result arrange(List<Engine.Node> original,Random random){
        if(original.isEmpty())return new Result(List.of(),0,"Empty");
        Map<String,Engine.Node> index=GraphFixer.index(original);
        Map<String,Set<String>> parents=new HashMap<>(),children=new HashMap<>();
        Map<String,Integer> rank=new HashMap<>();
        List<Link> links=new ArrayList<>();
        for(var n:original){parents.put(n.id(),new LinkedHashSet<>());children.put(n.id(),new LinkedHashSet<>());rank.put(n.id(),0);}
        for(var c:ConnectionEdits.cables(original)){
            String a=c.source(),b=c.dest();if(!index.containsKey(a)||!index.containsKey(b)||a.equals(b))continue;
            boolean forward=c.port()==GraphFixer.Port.DATA&&!index.get(b).kind().equals("Delay");
            links.add(new Link(a,b,forward?3:c.port()==GraphFixer.Port.DATA?1.2:.65));
            if(forward){parents.get(b).add(a);children.get(a).add(b);}
        }
        // Longest-path ranks on the instantaneous data DAG. Invalid imported cycles
        // are still laid out: their unresolved edges become soft hints.
        Map<String,Integer> remaining=new HashMap<>();ArrayList<String> ready=new ArrayList<>(),order=new ArrayList<>();
        for(var n:original){int count=parents.get(n.id()).size();remaining.put(n.id(),count);if(count==0)ready.add(n.id());}
        while(!ready.isEmpty()){
            String id=ready.remove(random.nextInt(ready.size()));order.add(id);
            for(String b:children.get(id)){rank.put(b,Math.max(rank.get(b),rank.get(id)+1));if(remaining.merge(b,-1,Integer::sum)==0)ready.add(b);}
        }
        for(var n:original)if(!order.contains(n.id()))order.add(n.id());
        int depth=rank.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        // Slack produces different valid column assignments without inverting data flow.
        Map<String,Integer> latest=new HashMap<>();
        for(int i=order.size()-1;i>=0;i--){String id=order.get(i);int last=depth;for(String b:children.get(id))if(latest.containsKey(b))last=Math.min(last,latest.get(b)-1);latest.put(id,Math.max(rank.get(id),last));}
        for(String id:order){
            int first=rank.get(id);for(String a:parents.get(id))if(remaining.get(a)==0)first=Math.max(first,rank.get(a)+1);
            int last=Math.max(first,latest.get(id));Engine.Node n=index.get(id);
            int chosen=parents.get(id).isEmpty()&&(GraphRewire.root(n)||n.kind().equals("Delay"))?first:children.get(id).isEmpty()&&GraphRewire.sink(n)?last:first+random.nextInt(last-first+1);
            rank.put(id,chosen);
        }
        int columns=rank.values().stream().mapToInt(Integer::intValue).max().orElse(0)+1;
        List<List<String>> lanes=new ArrayList<>();for(int i=0;i<columns;i++)lanes.add(new ArrayList<>());
        for(var n:original)lanes.get(rank.get(n.id())).add(n.id());
        Map<String,Double> row=new HashMap<>();
        for(var lane:lanes){Collections.shuffle(lane,random);for(int i=0;i<lane.size();i++)row.put(lane.get(i),(i+.5)/lane.size());}
        double looseness=.25+random.nextDouble()*.7;int sweeps=2+random.nextInt(4);
        // Barycentric sweeps favor connected neighbors, with fresh random bias each run.
        for(int pass=0;pass<sweeps;pass++)for(int j=0;j<columns;j++){
            var lane=lanes.get(pass%2==0?j:columns-1-j);Map<String,Double> score=new HashMap<>();
            for(String id:lane){double sum=row.get(id),weight=1;for(var link:links){
                String neighbor=link.from().equals(id)?link.to():link.to().equals(id)?link.from():null;
                if(neighbor!=null){sum+=link.weight()*row.get(neighbor);weight+=link.weight();}
            }score.put(id,sum/weight+(random.nextDouble()-.5)*looseness);}
            lane.sort(Comparator.comparingDouble(score::get));for(int i=0;i<lane.size();i++)row.put(lane.get(i),(i+.5)/lane.size());
        }
        int gapX=90+random.nextInt(111),gapY=45+random.nextInt(66),x=30;
        Map<String,Engine.Node> moved=new HashMap<>();
        for(var lane:lanes){
            int width=0,total=0;for(String id:lane){var n=index.get(id);width=Math.max(width,n.width());total+=n.height()+gapY;}
            int y=30-total/2+random.nextInt(gapY+1);
            for(String id:lane){var n=index.get(id);moved.put(id,n.move(x+(width-n.width())/2,y));y+=n.height()+gapY+random.nextInt(21);}
            x+=width+gapX;
        }
        int top=moved.values().stream().mapToInt(Engine.Node::y).min().orElse(0);
        List<Engine.Node> result=original.stream().map(n->{var m=moved.get(n.id());return m.move(m.x(),m.y()-top+30);}).toList();
        return new Result(result,columns,looseness>.6?"Loose":"Clustered");
    }
}
