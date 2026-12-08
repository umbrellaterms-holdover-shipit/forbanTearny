package ganglion;

import java.util.*;
final class ConnectionEdits {
    record Cable(String dest,GraphFixer.Port port,String ref,int occurrence){String source(){return Engine.refNode(ref);}}
    static List<Cable> cables(Engine.Node n){
        List<Cable> result=new ArrayList<>();Map<String,Integer> counts=new HashMap<>();
        ArrayList<String> data=new ArrayList<>();if(n.input()!=null)data.add(n.input());data.addAll(n.extraInputs());
        for(String ref:data)result.add(new Cable(n.id(),GraphFixer.Port.DATA,ref,counts.merge(ref,1,Integer::sum)-1));
        for(var p:List.of(GraphFixer.Port.ACTIVATION,GraphFixer.Port.REWARD,GraphFixer.Port.MUTATION)){String ref=GraphFixer.get(n,p);if(ref!=null)result.add(new Cable(n.id(),p,ref,0));}
        return result;
    }
    static List<Cable> cables(List<Engine.Node> nodes){return nodes.stream().flatMap(n->cables(n).stream()).toList();}
    static Engine.Node data(Engine.Node n,List<String> refs){return n.wire(refs.isEmpty()?null:refs.get(0)).extras(refs.isEmpty()?List.of():refs.subList(1,refs.size()));}
    static Engine.Node retain(Engine.Node n,Set<Cable> locked){
        var edges=cables(n);Engine.Node out=n.wire(null).extras(List.of()).function(null).learn(n.learning().reward(null).mutation(null));List<String> data=new ArrayList<>();
        for(Cable c:edges)if(locked.contains(c)){if(c.port()==GraphFixer.Port.DATA)data.add(c.ref());else out=GraphFixer.set(out,c.port(),c.ref());}
        return data(out,data);
    }
    static Engine.Node remove(Engine.Node n,Cable target){
        if(!cables(n).contains(target))return n;
        if(target.port()!=GraphFixer.Port.DATA)return GraphFixer.set(n,target.port(),null);
        return data(n,cables(n).stream().filter(c->c.port()==GraphFixer.Port.DATA&&!c.equals(target)).map(Cable::ref).toList());
    }
    static Set<Cable> afterDelete(Set<Cable> locked,Cable removed){
        Set<Cable> result=new HashSet<>();for(Cable c:locked){if(c.equals(removed))continue;
            if(c.port()==GraphFixer.Port.DATA&&removed.port()==c.port()&&c.dest().equals(removed.dest())&&c.ref().equals(removed.ref())&&c.occurrence()>removed.occurrence())c=new Cable(c.dest(),c.port(),c.ref(),c.occurrence()-1);
            result.add(c);
        }return result;
    }
    static Set<String> endpoints(Set<Cable> locked){Set<String> ids=new HashSet<>();for(Cable c:locked){ids.add(c.dest());ids.add(c.source());}return ids;}
    static void save(Properties p,List<Engine.Node> nodes,Set<Cable> locked){
        for(int i=0;i<nodes.size();i++){List<Cable> edges=cables(nodes.get(i));StringJoiner s=new StringJoiner(",");for(int j=0;j<edges.size();j++)if(locked.contains(edges.get(j)))s.add(Integer.toString(j));if(s.length()>0)p.setProperty(i+".lockedCables",s.toString());}
    }
    static Set<Cable> load(Properties p,List<Engine.Node> nodes){
        Set<Cable> result=new HashSet<>();for(int i=0;i<nodes.size();i++){List<Cable> edges=cables(nodes.get(i));for(String v:p.getProperty(i+".lockedCables","").split(",")){try{int j=Integer.parseInt(v);if(j>=0&&j<edges.size())result.add(edges.get(j));}catch(NumberFormatException ignored){}}}return result;
    }
}
