package ganglion;

import capabilities.GraphTraversal;
import java.util.*;

/** Wire existing nodes only. No allocation of processors, no layout changes. */
final class GraphFixer {
    record Issue(String node,String port,String message){}
    record Result(List<Engine.Node> nodes,int added,int removed,List<Issue> issues){}
    enum Port {DATA,ACTIVATION,REWARD,MUTATION}
    enum Signal {MONO,CHANNELS,TENSOR,UNKNOWN}
    static boolean required(Engine.Node n){
        return switch(n.kind()){
            case "Sine","Microphone","Webcam","File","Function Input" -> false;
            case "WAV" -> n.file().isBlank();
            case "Keflex" -> n.ingest();
            default -> true;
        };
    }
    static boolean multi(Engine.Node n){return Set.of("Mixer","Concatenate","Dense","Conv1D","Conv2D").contains(n.kind());}
    static String get(Engine.Node n,Port p){return switch(p){case DATA->n.input();case ACTIVATION->n.function();case REWARD->n.learning().reward();case MUTATION->n.learning().mutation();};}
    static Engine.Node set(Engine.Node n,Port p,String value){return switch(p){
        case DATA->n.wire(value);case ACTIVATION->n.function(value);
        case REWARD->n.learn(n.learning().reward(value));case MUTATION->n.learn(n.learning().mutation(value));
    };}
    static boolean allowed(List<Engine.Node> nodes,Engine.Node n,Port p,String ref){
        return switch(p){case DATA->Engine.canWire(nodes,ref,n.id());case ACTIVATION->Engine.canFunction(nodes,ref,n.id());case REWARD,MUTATION->Engine.canLearningFunction(nodes,ref,n.id());};
    }
    static Map<String,Engine.Node> index(List<Engine.Node> nodes){
        Map<String,Engine.Node> m=new LinkedHashMap<>();for(var n:nodes)m.put(n.id(),n);return m;
    }
    static boolean referencedAsFunction(String id,List<Engine.Node> nodes){
        for(var n:nodes)for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION))if(Objects.equals(id,Engine.refNode(get(n,p))))return true;
        return false;
    }
    static boolean ready(Engine.Node n,Map<String,Engine.Node> m,Set<String> stack){
        if(n==null||!stack.add(n.id()))return false;
        try{
            if(n.kind().equals("Delay"))return true; // explicit previous-tick state
            if(n.kind().equals("File")&&n.file().isBlank())return false;
            if(n.input()==null&&required(n))return multi(n)&&!n.extraInputs().isEmpty()&&n.extraInputs().stream().allMatch(id->ready(m.get(id),m,stack));
            if(n.input()!=null&&!ready(m.get(n.input()),m,stack))return false;
            for(String id:n.extraInputs())if(!ready(m.get(id),m,stack))return false;
            return true;
        }finally{stack.remove(n.id());}
    }
    /** A standalone signal must not require a caller-supplied Function Input.
     * A mixer itself remains productive if at least one of its branches can run. */
    static boolean streamReady(Engine.Node n,Map<String,Engine.Node> m,Set<String> stack){
        if(n==null||!stack.add(n.id()))return false;
        try{
            if(n.kind().equals("Function Input"))return false;
            if(n.kind().equals("Delay"))return true;
            if(n.kind().equals("Mixer")){
                if(streamReady(m.get(n.input()),m,stack))return true;
                for(String id:n.extraInputs())if(streamReady(m.get(id),m,stack))return true;
                return false;
            }
            if(n.kind().equals("File")&&n.file().isBlank())return false;
            if(n.input()==null&&required(n)&&!(multi(n)&&!n.extraInputs().isEmpty()))return false;
            if(n.input()!=null&&!streamReady(m.get(n.input()),m,stack))return false;
            for(String id:n.extraInputs())if(!streamReady(m.get(id),m,stack))return false;
            return true;
        }finally{stack.remove(n.id());}
    }
    static boolean mixerSource(Engine.Node source,Engine.Node dest,Map<String,Engine.Node> m){
        return source!=null&&!source.kind().equals("Observe")&&streamReady(source,m,new HashSet<>())&&!depends(source.id(),dest.id(),m,new HashSet<>());
    }
    static boolean autoMixerSource(Engine.Node source,Engine.Node dest,Map<String,Engine.Node> m,Set<String> failed){
        return mixerSource(source,dest,m)&&!failed.contains(source.id())&&!Set.of("Keflex","Microphone").contains(source.kind());
    }
    static Signal signal(Engine.Node n,Map<String,Engine.Node> m,Set<String> seen){
        if(n==null||!seen.add(n.id()))return Signal.UNKNOWN;
        Signal input=signal(m.get(n.input()),m,seen);
        return switch(n.kind()){
            case "Sine","Microphone","Webcam","Audio Fit","Mixer","Audio Mix","Repeat"->Signal.MONO;
            case "File","Keflex"->n.units()==0?Signal.MONO:Signal.TENSOR;
            case "WAV"->n.input()==null?Signal.MONO:input;
            case "Observe","Gain","Activation"->input;
            case "Conv1D"->input==Signal.MONO||input==Signal.CHANNELS?Signal.CHANNELS:Signal.UNKNOWN;
            case "Dense"->input==Signal.CHANNELS?Signal.CHANNELS:Signal.TENSOR;
            case "GRU","RMS","Concatenate"->Signal.TENSOR;
            default->Signal.UNKNOWN;
        };
    }
    static boolean compatibleData(Engine.Node dest,Engine.Node source,Map<String,Engine.Node> m){
        Signal s=signal(source,m,new HashSet<>());
        if(dest.kind().equals("Mixer"))return mixerSource(source,dest,m);
        if(dest.kind().equals("Audio Mix"))return s==Signal.MONO||s==Signal.CHANNELS||s==Signal.UNKNOWN;
        return true;
    }
    // Follow actual argument evaluation and direct callable links. Ordinary signals read
    // the previous frame, but auto-wiring still prefers independent suppliers.
    static boolean depends(String start,String target,Map<String,Engine.Node> m,Set<String> seen){
        return GraphTraversal.reaches(start,target,seen,key->{
            Engine.Node n=m.get(key);if(n==null||n.kind().equals("Delay"))return List.of();
            var dependencies=new ArrayList<>(Engine.dataDependencies(n));
            for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION)){
                String ref=get(n,p),id=Engine.refNode(ref);if(id==null)continue;
                Engine.Node f=m.get(id);
                boolean immediate=!Engine.signalRef(ref)||Engine.argumentRoot(id,m)!=null||f!=null&&Engine.providesFunction(f.kind())&&(f.kind().equals("Keflex")||f.input()==null);
                if(immediate)dependencies.add(id);
            }
            return dependencies;
        });
    }
    static double distance(Engine.Node a,Engine.Node b){
        double dx=(double)b.x()-a.x(),dy=(double)b.y()-a.y();
        return Math.hypot(dx-154,dy)+(dx<0?600:0);
    }
    static int uses(String id,List<Engine.Node> nodes){
        int count=0;for(var n:nodes){if(id.equals(n.input()))count++;for(String extra:n.extraInputs())if(id.equals(extra))count++;
            for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION))if(id.equals(Engine.refNode(get(n,p))))count++;
        }return count;
    }
    /** All ports count toward reuse, regardless of whether a source is a signal or callable. */
    static int localUses(Engine.Node dest,String id,Port except){
        int count=0;
        for(Port p:Port.values())if(p!=except&&Objects.equals(id,Engine.refNode(get(dest,p))))count++;
        for(String extra:dest.extraInputs())if(id.equals(extra))count++;
        return count;
    }
    static String candidate(List<Engine.Node> nodes,Engine.Node dest,Port port){
        return candidate(nodes,dest,port,false,Set.of());
    }
    static String candidate(List<Engine.Node> nodes,Engine.Node dest,Port port,boolean distinctOnly){return candidate(nodes,dest,port,distinctOnly,Set.of());}
    static String candidate(List<Engine.Node> nodes,Engine.Node dest,Port port,boolean distinctOnly,Set<String> failed){
        Map<String,Engine.Node> m=index(nodes);String best=null;double score=Double.POSITIVE_INFINITY;int bestLocal=Integer.MAX_VALUE;
        for(Engine.Node source:nodes){
            if(source.id().equals(dest.id()))continue;
            int local=localUses(dest,source.id(),port);
            if(distinctOnly&&local>0)continue;
            boolean direct=port!=Port.DATA&&Engine.providesFunction(source.kind())&&(source.kind().equals("Keflex")||source.input()==null);
            if(!direct&&!ready(source,m,new HashSet<>()))continue;
            String root=Engine.argumentRoot(source.id(),m);
            if(port==Port.DATA){
                if(source.kind().equals("Observe")||!compatibleData(dest,source,m))continue;
                if(dest.kind().equals("Delay")&&(!streamReady(source,m,new HashSet<>())||failed.contains(source.id())))continue;
                if(dest.kind().equals("Mixer")&&!autoMixerSource(source,dest,m,failed))continue;
                if(root!=null&&Set.of("Mixer","Audio Fit","Audio Mix").contains(dest.kind()))continue;
                // A callable already assigned to a function slot should remain independent
                // if there is an ordinary data source to choose instead.
            }
            String ref=port==Port.DATA||direct?source.id():Engine.signal(source.id());
            boolean feedback=depends(source.id(),dest.id(),m,new HashSet<>());
            boolean delayed=port==Port.DATA&&dest.kind().equals("Delay")||port!=Port.DATA&&!direct&&root==null&&Engine.signalRef(ref)&&Set.of("Dense","Conv1D","Conv2D","Gain","Mixer","Delay","Repeat").contains(source.kind());
            if(!allowed(nodes,dest,port,ref)||feedback&&!delayed)continue;
            double cost=distance(source,dest)+Math.pow(uses(source.id(),nodes),1.5)*90;
            if(port==Port.DATA){
                if(root!=null)cost+=250;
                if(dest.kind().equals("Delay")&&feedback)cost-=1_000_000;
                if(dest.kind().equals("Delay")&&source.kind().equals("Delay"))cost+=source.input()==null?10_000:-250;
                if(source.kind().equals("Delay")&&source.input()==null&&!dest.kind().equals("Delay"))cost+=10_000;
                if(source.kind().equals("Keflex")&&referencedAsFunction(source.id(),nodes))cost+=500;
                if(dest.kind().equals("Observe")&&signal(source,m,new HashSet<>())==Signal.MONO)cost-=100;
            }else{
                if(root!=null)cost-=35;
                if(source.kind().equals("Observe"))cost+=150;
                if(feedback)cost+=100; // legal previous-tick signals, prefer independent suppliers when otherwise equal
            }
            // Diversity is a priority, not a small distance penalty. A source already used
            // on this destination loses to every compatible unused source.
            if(local<bestLocal||local==bestLocal&&cost<score){bestLocal=local;score=cost;best=ref;}
        }
        return best;
    }
    /** Optionally introduce a visible Repeat branch without replacing any existing wire.
     * Only UI-requested Fix invokes this variant; ordinary validation remains pure repair. */
    static Result fixWithRepeat(List<Engine.Node> original,boolean diversifyExisting,Set<String> failed,Random random){
        Result result=fix(original,diversifyExisting,failed);
        if(diversifyExisting||result.nodes().size()>=500||result.nodes().stream().anyMatch(n->n.kind().equals("Repeat"))||random.nextInt(4)!=0)return result;
        var nodes=new ArrayList<>(result.nodes());var index=index(nodes);
        List<Engine.Node> mixers=nodes.stream().filter(n->n.kind().equals("Mixer")&&n.input()!=null).toList();
        List<Engine.Node> sources=nodes.stream().filter(n->Engine.trainable(n.kind())&&!failed.contains(n.id())&&streamReady(n,index,new HashSet<>())).toList();
        if(mixers.isEmpty()||sources.isEmpty())return result;
        Engine.Node dest=mixers.get(random.nextInt(mixers.size()));
        sources=sources.stream().filter(n->!depends(n.id(),dest.id(),index,new HashSet<>())).toList();
        if(sources.isEmpty())return result;
        Engine.Node parent=sources.get(random.nextInt(sources.size()));
        Engine.Node loop=new Engine.Node(UUID.randomUUID().toString(),"Repeat",0,0,32,"linear",RepeatMemory.random(random).encode(),false,parent.id());
        loop=GraphGrowth.place(loop,parent,nodes,random);nodes.add(loop);
        ArrayList<String> extras=new ArrayList<>(dest.extraInputs());extras.add(loop.id());nodes.set(nodes.indexOf(dest),dest.extras(extras));
        return new Result(List.copyOf(nodes),result.added()+2,result.removed(),result.issues());
    }
    static Result fix(List<Engine.Node> original){return fix(original,false);}
    static Result fix(List<Engine.Node> original,boolean diversifyExisting){return fix(original,diversifyExisting,Set.of());}
    static Result fix(List<Engine.Node> original,boolean diversifyExisting,Set<String> failed){
        ArrayList<Engine.Node> nodes=new ArrayList<>(original);ArrayList<Issue> issues=new ArrayList<>();
        int added=0,removed=0;
        // Remove malformed references, retain existing legal edges (including Delay feedback).
        for(int i=0;i<nodes.size();i++){
            Engine.Node n=nodes.get(i);
            for(Port p:Port.values()){
                String ref=get(n,p);if(ref!=null&&!allowed(nodes,n,p,ref)){n=set(n,p,null);nodes.set(i,n);removed++;}
            }
            ArrayList<String> extra=new ArrayList<>();for(String id:n.extraInputs()){
                if(multi(n)&&Engine.canWire(nodes,id,n.id()))extra.add(id);else removed++;
            }
            if(multi(n)&&n.input()==null&&!extra.isEmpty()){n=n.wire(extra.remove(0));}
            nodes.set(i,n.extras(extra));
        }
        // Fill data ports from productive roots outward. Left-to-right spatial order is a
        // preference, not a restriction; fan-out is never capped.
        ArrayList<Integer> order=new ArrayList<>();for(int i=0;i<nodes.size();i++)order.add(i);
        order.sort(Comparator.comparingInt((Integer i)->nodes.get(i).x()).thenComparingInt(i->nodes.get(i).y()));
        // Sinks last so a loose processor is not bypassed just because its input was empty.
        order.sort(Comparator.comparingInt(i->nodes.get(i).kind().equals("Delay")?2:Set.of("Observe","Mixer","Audio Fit","Audio Mix").contains(nodes.get(i).kind())?1:0));
        for(int pass=0;pass<nodes.size();pass++){
            boolean changed=false;
            for(int i:order){
                Engine.Node n=nodes.get(i);
                if(n.input()!=null||!required(n)||n.kind().equals("Delay"))continue;
                if(Engine.providesFunction(n.kind())&&referencedAsFunction(n.id(),nodes)&&!n.ingest())continue;
                String ref=candidate(nodes,n,Port.DATA,false,failed);
                if(ref!=null){nodes.set(i,n.wire(ref));added++;changed=true;}
            }
            if(!changed)break;
        }
        // Now that ordinary input repair has had a chance to complete upstream paths,
        // remove structurally invalid mixer edges. Runtime failures may be transient:
        // keep those existing connections, but don't add more failed suppliers.
        for(int i:order){
            Engine.Node n=nodes.get(i);if(!n.kind().equals("Mixer"))continue;
            Map<String,Engine.Node> m=index(nodes);
            ArrayList<String> valid=new ArrayList<>(),ids=new ArrayList<>();
            if(n.input()!=null)ids.add(n.input());ids.addAll(n.extraInputs());
            for(String id:ids){
                if(mixerSource(m.get(id),n,m))valid.add(id);
                else removed++;
            }
            n=n.wire(valid.isEmpty()?null:valid.remove(0)).extras(valid);nodes.set(i,n);
            if(n.input()==null){
                String ref=candidate(nodes,n,Port.DATA,false,failed);
                if(ref!=null){nodes.set(i,n.wire(ref));added++;}
            }
        }
        // A free Delay is an explicit request for temporal state. Attach it to
        // an existing productive mixer, preferring one that can close a loop.
        // No nodes are allocated, and existing primary data edges remain intact.
        for(int i:order){
            Engine.Node delay=nodes.get(i);
            if(!delay.kind().equals("Delay"))continue;
            if(uses(delay.id(),nodes)==0){
                Map<String,Engine.Node> m=index(nodes);Engine.Node best=null;double bestCost=Double.POSITIVE_INFINITY;
                for(Engine.Node mixer:nodes){
                    if(!mixer.kind().equals("Mixer")||mixer.input()==null||!streamReady(mixer,m,new HashSet<>())||!Engine.canWire(nodes,delay.id(),mixer.id()))continue;
                    if(delay.input()!=null&&!depends(delay.input(),mixer.id(),m,new HashSet<>()))continue;
                    boolean neuralDownstream=nodes.stream().anyMatch(n->Engine.trainable(n.kind())&&depends(n.id(),mixer.id(),m,new HashSet<>()));
                    double cost=distance(delay,mixer)-(neuralDownstream?100000:0);
                    if(cost<bestCost){best=mixer;bestCost=cost;}
                }
                if(best!=null){
                    ArrayList<String> extras=new ArrayList<>(best.extraInputs());extras.add(delay.id());
                    nodes.set(nodes.indexOf(best),best.extras(extras));added++;
                }
            }
            if(delay.input()==null){
                String ref=candidate(nodes,delay,Port.DATA,false,failed);
                if(ref!=null){nodes.set(i,delay.wire(ref));added++;}
            }
        }
        // A mixer/concatenate has expandable input ports, not a required number of inputs.
        // Attach otherwise-unused productive leaves to an already placed compatible merge.
        for(int i:order){
            Engine.Node n=nodes.get(i);if(!Set.of("Mixer","Concatenate").contains(n.kind())||n.input()==null)continue;
            for(Engine.Node source:List.copyOf(nodes)){
                Map<String,Engine.Node> m=index(nodes);
                if(n.kind().equals("Mixer")&&!autoMixerSource(source,n,m,failed))continue;
                if(source.id().equals(n.id())||Set.of("Observe","Function Input","Keflex").contains(source.kind())||uses(source.id(),nodes)!=0||!ready(source,m,new HashSet<>())||Engine.argumentRoot(source.id(),m)!=null||!compatibleData(n,source,m)||!Engine.canWire(nodes,source.id(),n.id())||depends(source.id(),n.id(),m,new HashSet<>()))continue;
                ArrayList<String> extras=new ArrayList<>(n.extraInputs());extras.add(source.id());n=n.extras(extras);nodes.set(i,n);added++;
            }
        }
        for(int i:order){
            Engine.Node n=nodes.get(i);
            for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION)){
                if(p==Port.ACTIVATION?!Engine.acceptsFunction(n.kind()):!Engine.trainable(n.kind()))continue;
                if(get(n,p)!=null)continue;
                String ref=candidate(nodes,n,p);
                if(ref!=null){n=set(n,p,ref);nodes.set(i,n);added++;}
            }
        }
        if(diversifyExisting){
            // Explicit opt-in: retain data wiring and the first use of each supplier.
            // Only redundant function connections are eligible for replacement.
            for(int i:order){
                Engine.Node n=nodes.get(i);Set<String> used=new HashSet<>();
                if(n.input()!=null)used.add(n.input());used.addAll(n.extraInputs());
                for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION)){
                    String ref=get(n,p);if(ref==null)continue;
                    String id=Engine.refNode(ref);
                    if(used.add(id))continue;
                    String alternative=candidate(nodes,n,p,true);
                    if(alternative!=null){
                        n=set(n,p,alternative);nodes.set(i,n);used.add(Engine.refNode(alternative));added++;removed++;
                    }
                }
            }
        }
        Map<String,Engine.Node> m=index(nodes);
        for(Engine.Node n:nodes){
            if(n.kind().equals("File")&&n.file().isBlank())issues.add(new Issue(n.id(),"Source","Choose a source file."));
            if(required(n)&&n.input()==null&&n.extraInputs().isEmpty()&&!(Engine.providesFunction(n.kind())&&referencedAsFunction(n.id(),nodes)&&!n.ingest()))
                issues.add(new Issue(n.id(),"Input","No compatible output available without creating a cycle. "+(n.kind().equals("Audio Mix")?"Needs audio or a Sonify output.":"Add or connect a productive source.")));
            if(n.input()!=null&&!ready(m.get(n.input()),m,new HashSet<>()))issues.add(new Issue(n.id(),"Input","Upstream output has no complete source path."));
            if(n.input()!=null&&!compatibleData(n,m.get(n.input()),m))issues.add(new Issue(n.id(),"Input","Existing connection does not produce compatible audio; connect Sonify or Audio Mix."));
            for(String extra:n.extraInputs())if(!ready(m.get(extra),m,new HashSet<>())||!compatibleData(n,m.get(extra),m))issues.add(new Issue(n.id(),"Extra input","An existing input is unavailable or incompatible."));
            if(n.kind().equals("Mixer")){
                ArrayList<String> inputs=new ArrayList<>(n.extraInputs());if(n.input()!=null)inputs.add(n.input());
                for(String id:inputs)if(failed.contains(id))issues.add(new Issue(n.id(),"Mixer input","A connected source failed in the last frame; it will be skipped until it recovers."));
            }
            for(Port p:List.of(Port.ACTIVATION,Port.REWARD,Port.MUTATION)){
                if(p==Port.ACTIVATION?!Engine.acceptsFunction(n.kind()):!Engine.trainable(n.kind()))continue;
                String label=switch(p){case ACTIVATION->"Activation";case REWARD->"Reward";default->"Mutation";};
                String ref=get(n,p);
                if(ref==null)issues.add(new Issue(n.id(),label,"No independent compatible output to fill this slot. Built-in default remains active."));
                else{
                    Engine.Node f=m.get(Engine.refNode(ref));
                    boolean direct=f!=null&&Engine.providesFunction(f.kind())&&(!Engine.signalRef(ref)||f.kind().equals("Keflex")||f.input()==null);
                    if(!direct&&!ready(f,m,new HashSet<>()))issues.add(new Issue(n.id(),label,"Connected function output has no complete source path."));
                }
            }
        }
        return new Result(List.copyOf(nodes),added,removed,List.copyOf(issues));
    }
}
