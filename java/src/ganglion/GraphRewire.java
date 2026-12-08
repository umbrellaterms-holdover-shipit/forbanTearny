package ganglion;

import java.util.*;

/** Recompose existing organs without allocating processors or moving them. */
final class GraphRewire {
    record Result(List<Engine.Node> nodes,String law,int changed,Set<ConnectionEdits.Cable> locked){}
    static boolean root(Engine.Node n){return !GraphFixer.required(n)||n.kind().equals("Keflex")&&!n.ingest();}
    static boolean sink(Engine.Node n){return Set.of("Mixer","Observe","Muscle Output","Audio Mix","Audio Fit").contains(n.kind());}
    static Result rewire(List<Engine.Node> original,Random random){return rewire(original,random,Set.of());}
    static Result rewire(List<Engine.Node> original,Random random,Set<ConnectionEdits.Cable> locked){
        double locality=random.nextDouble()*2,competition=1+random.nextDouble()*4,recurrence=random.nextDouble(),convergence=random.nextDouble();
        int communities=1+random.nextInt(4);
        Map<String,Integer> groups=new HashMap<>();for(var n:original)groups.put(n.id(),random.nextInt(communities));
        ArrayList<Engine.Node> nodes=new ArrayList<>();
        for(var n:original)nodes.add(ConnectionEdits.retain(n,locked));
        Set<ConnectionEdits.Cable> retained=Set.copyOf(ConnectionEdits.cables(nodes));
        ArrayList<String> order=new ArrayList<>();for(var n:nodes)order.add(n.id());Collections.shuffle(order,random);
        Map<String,Engine.Node> index=GraphFixer.index(nodes);ArrayList<String> ready=new ArrayList<>();
        for(var n:nodes)if(root(n)&&!n.kind().equals("Function Input")&&!n.kind().equals("Muscle Output")&&GraphFixer.streamReady(n,index,new HashSet<>())||n.kind().equals("Delay"))ready.add(n.id());
        // First processors, then mixers, then terminal consumers.
        for(int phase=0;phase<3;phase++)for(String id:order){
            Engine.Node n=index.get(id);if(root(n)||n.kind().equals("Delay"))continue;
            int stage=n.kind().equals("Mixer")?1:sink(n)?2:0;if(stage!=phase)continue;
            String picked=n.input();if(picked==null){picked=pick(nodes,n,GraphFixer.Port.DATA,ready,Set.of(),groups,locality,competition,random);if(picked==null)continue;n=n.wire(picked);put(nodes,index,n);}
            if(GraphFixer.multi(n)){
                int limit=n.kind().equals("Conv2D")?2+random.nextInt(3):1+(random.nextDouble()<convergence?1+random.nextInt(2):0);
                ArrayList<String> extras=new ArrayList<>(n.extraInputs());Set<String> used=new HashSet<>(extras);used.add(picked);
                for(int j=1+extras.size();j<limit;j++){String next=pick(nodes,n,GraphFixer.Port.DATA,ready,used,groups,locality,competition,random);if(next==null)break;used.add(next);extras.add(next);n=n.extras(extras);put(nodes,index,n);}
            }
            if((!sink(n)||n.kind().equals("Mixer"))&&GraphFixer.streamReady(n,index,new HashSet<>())&&!ready.contains(id))ready.add(id);
        }
        for(String id:order){Engine.Node n=index.get(id);if(!n.kind().equals("Delay")||n.input()!=null)continue;
            List<String> feedback=ready.stream().filter(x->!x.equals(id)&&GraphFixer.depends(x,id,index,new HashSet<>())).toList();
            String src=pick(nodes,n,GraphFixer.Port.DATA,recurrence>.5&&!feedback.isEmpty()?feedback:ready,Set.of(),groups,locality,competition,random);
            if(src!=null)put(nodes,index,n.wire(src));
        }
        for(var n:nodes)if(!ready.contains(n.id())&&!sink(n)&&GraphFixer.streamReady(n,index,new HashSet<>())&&!n.kind().equals("Function Input"))ready.add(n.id());
        for(String id:order){Engine.Node n=index.get(id);if(!Engine.trainable(n.kind()))continue;
            Set<String> used=new HashSet<>(n.extraInputs());if(n.input()!=null)used.add(n.input());
            for(GraphFixer.Port p:List.of(GraphFixer.Port.ACTIVATION,GraphFixer.Port.REWARD,GraphFixer.Port.MUTATION)){
                if(GraphFixer.get(n,p)!=null)continue;
                String src=pick(nodes,n,p,ready,used,groups,locality,competition,random);
                if(src==null)src=pick(nodes,n,p,ready,Set.of(),groups,locality,competition,random);
                if(src!=null){used.add(Engine.refNode(src));n=GraphFixer.set(n,p,src);put(nodes,index,n);}
            }
        }
        int changed=0;for(int i=0;i<nodes.size();i++)if(!nodes.get(i).equals(original.get(i)))changed++;
        return new Result(List.copyOf(nodes),communities+" territories · "+(locality>1?"local":"dispersed")+" · "+(recurrence>.5?"feedback":"branching"),changed,retained);
    }
    static void put(List<Engine.Node> nodes,Map<String,Engine.Node> index,Engine.Node n){nodes.set(nodes.indexOf(index.get(n.id())),n);index.put(n.id(),n);}
    static String pick(List<Engine.Node> nodes,Engine.Node dest,GraphFixer.Port port,List<String> pool,Set<String> used,Map<String,Integer> groups,double locality,double competition,Random r){
        Map<String,Engine.Node> m=GraphFixer.index(nodes);String best=null;double score=Double.POSITIVE_INFINITY;
        for(String id:pool){Engine.Node src=m.get(id);if(src==null||id.equals(dest.id())||used.contains(id)||src.kind().equals("Muscle Output"))continue;
            if(port==GraphFixer.Port.DATA&&dest.kind().equals("Mixer")&&!GraphFixer.autoMixerSource(src,dest,m,Set.of()))continue;
            if(port==GraphFixer.Port.DATA&&!GraphFixer.compatibleData(dest,src,m))continue;
            String ref=port==GraphFixer.Port.DATA||src.kind().equals("Keflex")?id:Engine.signal(id);
            if(!GraphFixer.allowed(nodes,dest,port,ref))continue;
            if(port!=GraphFixer.Port.DATA&&src.kind().equals("Keflex")&&GraphFixer.depends(id,dest.id(),m,new HashSet<>()))continue;
            double cost=r.nextDouble()*12+competition*Math.log1p(GraphFixer.uses(id,nodes))*3+locality*Math.log1p(Math.hypot(src.x()-dest.x(),src.y()-dest.y())/150);
            if(!Objects.equals(groups.get(id),groups.get(dest.id())))cost+=locality*3;
            if(cost<score){score=cost;best=ref;}
        }
        return best;
    }
}
