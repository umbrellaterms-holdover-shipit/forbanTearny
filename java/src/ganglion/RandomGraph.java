package ganglion;

import java.util.*;
import java.util.function.DoubleSupplier;

/** Generate editable, bounded feed-forward patches using an interchangeable source of draws.
 * IDs are identity only; every architectural choice comes from the supplied randomness.
 * Constant or highly biased draws remain valid; no rejection loops.
 */
final class RandomGraph {
    record Options(int processors,int branchPercent,int functionPercent,boolean learning,String input,boolean recurrent){
        Options(int processors,int branchPercent,int functionPercent,boolean learning,String input){this(processors,branchPercent,functionPercent,learning,input,false);}
        Options{
            if(processors<1||processors>24||branchPercent<0||branchPercent>100||functionPercent<0||functionPercent>100||!"Microphone".equals(input))
                throw new IllegalArgumentException("Invalid random graph settings");
        }
    }
    record Patch(List<Engine.Node> nodes,String output){}
    final DoubleSupplier source;
    RandomGraph(DoubleSupplier source){this.source=Objects.requireNonNull(source);}
    int pick(int n){
        if(n<1)throw new IllegalArgumentException("Empty choices");
        double d=source.getAsDouble();
        if(!Double.isFinite(d)||d<0||d>=1)throw new IllegalArgumentException("Random source must return [0,1)");
        return Math.min(n-1,(int)(d*n));
    }
    boolean chance(int percent){return pick(100)<percent;}
    <T> T one(List<T> list){return list.get(pick(list.size()));}
    Engine.Node node(String kind,int units,String activation){
        return new Engine.Node(UUID.randomUUID().toString(),kind,0,0,units,activation,"",false,null);
    }
    String supplier(List<Engine.Node> data,Set<String> used){
        List<Engine.Node> unused=data.stream().filter(n->!used.contains(n.id())).toList();
        Engine.Node n=one(unused.isEmpty()?data:unused);used.add(n.id());return Engine.signal(n.id());
    }
    Patch generate(Options options){return generate(options,List.of(node("Microphone",4800,"linear")));}
    Patch generate(Options options,List<Engine.Node> inputs){
        if(inputs.isEmpty()||inputs.size()>480)throw new IllegalArgumentException("Select 1–480 inputs (project node budget applies)");
        if(inputs.stream().anyMatch(n->!Set.of("Microphone","WAV").contains(n.kind())||n.kind().equals("WAV")&&n.file().isBlank()||n.input()!=null||!n.extraInputs().isEmpty()||n.function()!=null||n.learning().reward()!=null||n.learning().mutation()!=null))throw new IllegalArgumentException("Random Graph accepts unconnected Microphone or selected Audio File inputs");
        ArrayList<Engine.Node> nodes=new ArrayList<>(),data=new ArrayList<>();
        HashMap<String,Integer> columns=new HashMap<>(),nextRow=new HashMap<>();
        // Layout is derived from depth, with unique row slots for data and function nodes.
        java.util.function.BiFunction<Engine.Node,Integer,Engine.Node> place=(n,col)->{
            int row=nextRow.merge(Integer.toString(col),1,Integer::sum)-1;
            columns.put(n.id(),col);
            return n.move(30+col*390,30+row*320);
        };
        Set<String> parents=new HashSet<>();
        ArrayList<Engine.Node> roots=new ArrayList<>();
        for(Engine.Node input:inputs){Engine.Node n=place.apply(input,0);nodes.add(n);roots.add(n); }
        data.addAll(roots);
        for(int i=0;i<options.processors();i++){
            Engine.Node parent=i<roots.size()?roots.get(i):chance(options.branchPercent())?one(data):data.get(data.size()-1);
            // The first layer is always a trainable neural layer. Later nodes may transform,
            // compress, or expand its representation. Widths keep all current shapes bounded.
            String kind=i==0?one(List.of("Dense","Conv1D","Conv2D")):one(List.of("Dense","Conv1D","Conv2D","Repeat"));
            int units=kind.equals("Conv2D")?one(List.of(2,4)):one(List.of(4,8,16,32));
            String activation="linear";
            Engine.Node n=node(kind,units,activation).wire(parent.id());
            if(kind.equals("Repeat"))n=RepeatMemory.configure(n,new RepeatMemory.Config(250+pick(9751),2+pick(5)));
            int col=columns.get(parent.id())+1;
            Set<String> used=new HashSet<>();used.add(parent.id());
            if(Engine.acceptsFunction(kind)&&chance(options.functionPercent()))n=n.function(supplier(data,used));
            if(Engine.trainable(kind)){
                Engine.Learning l=Engine.Learning.defaults().config(options.learning(),one(List.of(.002,.005,.01,.025)),one(List.of(5,10,20)));
                if(chance(options.functionPercent()))l=l.reward(supplier(data,used));
                if(chance(options.functionPercent()))l=l.mutation(supplier(data,used));
                n=n.learn(l);
            }
            n=place.apply(n,col);
            nodes.add(n);data.add(n);parents.add(parent.id());
        }
        List<Engine.Node> leaves=data.stream().filter(n->!parents.contains(n.id())&&!Set.of("Microphone","WAV").contains(n.kind())).toList();
        int col=leaves.stream().mapToInt(n->columns.get(n.id())).max().orElse(0)+1;
        // Mixer already sonifies arbitrary tensors, even for a single input.
        Engine.Node tail=place.apply(node("Mixer",32,"linear").wire(leaves.get(0).id()).extras(leaves.subList(1,leaves.size()).stream().map(Engine.Node::id).toList()),col);nodes.add(tail);
        if(options.recurrent()){
            // Inject recurrence after a neural transformation, never into a raw mic mixer.
            List<Engine.Node> processors=data.stream().filter(n->Engine.trainable(n.kind())).toList();
            Engine.Node first=processors.stream().filter(n->parents.contains(n.id())).findFirst().orElse(processors.get(0));
            Engine.Node feedback=place.apply(node("Delay",32,"linear").config(32,"linear",DelayMemory.setting(1+pick(10000)),false).wire(tail.id()),columns.get(first.id()));
            Engine.Node inputMix=place.apply(node("Mixer",32,"linear").wire(first.id()).extras(List.of(feedback.id())),columns.get(first.id())+1);
            for(int i=0;i<nodes.size();i++){
                Engine.Node n=nodes.get(i);
                if(first.id().equals(n.input()))n=n.wire(inputMix.id());
                if(n.extraInputs().contains(first.id()))n=n.extras(n.extraInputs().stream().map(id->id.equals(first.id())?inputMix.id():id).toList());
                nodes.set(i,n);
            }
            nodes.add(feedback);nodes.add(inputMix);
        }
        Engine.Node observer=place.apply(node("Observe",32,"linear").wire(tail.id()),columns.get(tail.id())+1);nodes.add(observer);String output=observer.id();
        if(nodes.size()>500)throw new IllegalArgumentException("Generated patch exceeds 500-node project budget; reduce inputs or processors");
        // Validate the entire patch against the same rules as manual wiring.
        Map<String,Engine.Node> generated=GraphFixer.index(nodes);
        for(Engine.Node n:nodes)if(n.kind().equals("Mixer")){
            if(generated.get(n.input()).kind().equals("Microphone")||n.extraInputs().stream().anyMatch(id->generated.get(id).kind().equals("Microphone")))throw new IllegalStateException("Raw microphone auto-connected to mixer");
        }
        if(nodes.stream().anyMatch(n->!Set.of("Microphone","WAV","Dense","Conv1D","Conv2D","Mixer","Observe","Delay","Repeat").contains(n.kind())))throw new IllegalStateException("Unexpected generated node kind");
        for(Engine.Node n:nodes){
            for(String extra:n.extraInputs())if(!Engine.canWire(nodes,extra,n.id()))throw new IllegalStateException("Invalid generated extra edge");
            if(n.input()!=null&&!Engine.canWire(nodes,n.input(),n.id()))throw new IllegalStateException("Invalid generated data edge");
            if(n.function()!=null&&!Engine.canFunction(nodes,n.function(),n.id()))throw new IllegalStateException("Invalid generated activation edge");
            if(n.learning().reward()!=null&&!Engine.canLearningFunction(nodes,n.learning().reward(),n.id()))throw new IllegalStateException("Invalid generated reward edge");
            if(n.learning().mutation()!=null&&!Engine.canLearningFunction(nodes,n.learning().mutation(),n.id()))throw new IllegalStateException("Invalid generated mutation edge");
        }
        return new Patch(List.copyOf(nodes),output);
    }
}
