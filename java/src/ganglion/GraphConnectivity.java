package ganglion;
import java.util.*;
/** Additive wiring: one new incoming cable per eligible destination per invocation. */
final class GraphConnectivity {
    record Result(List<Engine.Node> nodes,int added,int targets){}
    record Choice(GraphFixer.Port port,String ref,double score){}
    static Result increase(List<Engine.Node> original,Set<String> selected,Set<String> failed,Random random){
        var nodes=new ArrayList<>(original);var order=new ArrayList<>(original);Collections.shuffle(order,random);
        int added=0,targets=0;
        for(var old:order){
            if(!selected.isEmpty()&&!selected.contains(old.id()))continue;targets++;
            var index=GraphFixer.index(nodes);var dest=index.get(old.id());var used=new HashSet<String>();
            for(var edge:ConnectionEdits.cables(dest))used.add(edge.source());
            Choice best=null;
            for(var src:nodes){
                if(src.id().equals(dest.id())||src.kind().equals("Muscle Output")||failed.contains(src.id()))continue;
                boolean stream=GraphFixer.streamReady(src,index,new HashSet<>());
                boolean direct=Engine.providesFunction(src.kind())&&(src.kind().equals("Keflex")||src.input()==null);
                boolean callable=Engine.argumentRoot(src.id(),index)!=null;
                for(var port:List.of(GraphFixer.Port.DATA,GraphFixer.Port.REWARD,GraphFixer.Port.MUTATION)){
                    String ref;
                    if(port==GraphFixer.Port.DATA){
                        if(!stream||Engine.dataDependencies(dest).contains(src.id())||Objects.equals(dest.input(),src.id())||dest.input()!=null&&!GraphFixer.multi(dest)||!GraphFixer.compatibleData(dest,src,index))continue;
                        if(dest.kind().equals("Mixer")&&!GraphFixer.autoMixerSource(src,dest,index,failed))continue;
                        if(Engine.argumentRoot(dest.id(),index)!=null)continue;
                        ref=src.id();
                    }else{
                        if(GraphFixer.get(dest,port)!=null||!stream&&!direct&&!callable)continue;
                        ref=direct?src.id():Engine.signal(src.id());
                        if(direct&&GraphFixer.depends(src.id(),dest.id(),index,new HashSet<>()))continue;
                    }
                    if(!GraphFixer.allowed(nodes,dest,port,ref))continue;
                    double score=random.nextDouble()*5+Math.log1p(GraphFixer.uses(src.id(),nodes))+(used.contains(src.id())?8:0);
                    if(port==GraphFixer.Port.DATA&&dest.input()==null)score-=20;
                    else if(port!=GraphFixer.Port.DATA)score-=3;
                    if(best==null||score<best.score())best=new Choice(port,ref,score);
                }
            }
            if(best!=null){nodes.set(nodes.indexOf(dest),append(dest,best.port(),best.ref()));added++;}
        }
        return new Result(List.copyOf(nodes),added,targets);
    }
    static Engine.Node append(Engine.Node n,GraphFixer.Port port,String ref){
        if(port!=GraphFixer.Port.DATA||n.input()==null)return GraphFixer.set(n,port,ref);
        var extras=new ArrayList<>(n.extraInputs());extras.add(ref);return n.extras(extras);
    }
    static Engine.Node changeRole(List<Engine.Node> nodes,ConnectionEdits.Cable cable,GraphFixer.Port port){
        var index=GraphFixer.index(nodes);var n=index.get(cable.dest());var src=index.get(cable.source());
        if(n==null||src==null||!ConnectionEdits.cables(n).contains(cable)||port==cable.port())return null;
        var remaining=ConnectionEdits.remove(n,cable);
        if(port==GraphFixer.Port.DATA){if(remaining.input()!=null&&!GraphFixer.multi(n))return null;if(Engine.dataDependencies(remaining).contains(src.id())||Objects.equals(remaining.input(),src.id()))return null;}
        else if(GraphFixer.get(remaining,port)!=null)return null;
        String ref=port==GraphFixer.Port.DATA?src.id():Engine.providesFunction(src.kind())&&(src.kind().equals("Keflex")||src.input()==null)?src.id():Engine.signal(src.id());
        var patch=new ArrayList<>(nodes);patch.set(patch.indexOf(n),remaining);
        if(!GraphFixer.allowed(patch,remaining,port,ref)||port==GraphFixer.Port.DATA&&!GraphFixer.compatibleData(remaining,src,GraphFixer.index(patch)))return null;
        return append(remaining,port,ref);
    }
}
