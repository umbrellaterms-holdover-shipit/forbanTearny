package ganglion;

import java.util.*;

/** Incremental graph growth: existing nodes are immutable; neural and temporal nodes are added. */
final class GraphGrowth {
    record Result(List<Engine.Node> nodes,List<Engine.Node> added){}
    record Source(Engine.Node node,int[] shape){}
    static final List<Integer> WIDTHS=List.of(4,8,16,32);
    static Result grow(List<Engine.Node> original,int count,int frames,Random random){
        if(count<1||count>500-original.size())throw new IllegalArgumentException("Growth must fit the 500-node project limit.");
        if(frames<1)throw new IllegalArgumentException("Invalid audio block size");
        ArrayList<Engine.Node> nodes=new ArrayList<>(original),added=new ArrayList<>();
        Map<String,Engine.Node> index=GraphFixer.index(original);
        Map<String,int[]> estimated=new HashMap<>();
        ArrayList<Source> available=new ArrayList<>();
        ArrayList<Engine.Node> functions=new ArrayList<>();
        for(Engine.Node n:original){
            if(n.kind().equals("Keflex"))functions.add(n);
            if(n.kind().equals("Observe")||Engine.argumentRoot(n.id(),index)!=null||!GraphFixer.ready(n,index,new HashSet<>()))continue;
            int[] shape=shape(n,index,estimated,new HashSet<>(),frames);
            if(shape!=null&&shape.length<=2){
                available.add(new Source(n,shape));
                if(!n.kind().equals("Keflex"))functions.add(n);
            }
        }
        if(available.isEmpty())throw new IllegalArgumentException("Add a source or connected processing node before growing the graph.");
        for(int i=0;i<count;i++){
            // Existing neural branches remain eligible on every click; fan-out has no limit.
            List<Source> ordinary=available.stream().filter(s->!s.node().kind().equals("Keflex")).toList();
            List<Source> parents=ordinary.isEmpty()?available:ordinary;
            Source parent=parents.get(random.nextInt(parents.size()));
            String kind=switch(random.nextInt(5)){case 0->"Dense";case 1->"Conv1D";case 2->"Delay";case 3->"Conv2D";default->"Repeat";};
            if(kind.equals("Repeat")){
                Engine.Node loop=new Engine.Node(UUID.randomUUID().toString(),"Repeat",0,0,32,"linear",RepeatMemory.random(random).encode(),false,parent.node().id());
                loop=place(loop,parent.node(),nodes,random);nodes.add(loop);added.add(loop);available.add(new Source(loop,new int[]{frames}));functions.add(loop);continue;
            }
            if(kind.equals("Delay")){
                List<Source> earlier=parents.stream().filter(s->s.node().kind().equals("Delay")).toList();
                if(!earlier.isEmpty()&&random.nextInt(3)==0)parent=earlier.get(random.nextInt(earlier.size()));
                Engine.Node memory=new Engine.Node(UUID.randomUUID().toString(),"Delay",0,0,32,"linear","",false,parent.node().id());
                memory=place(DelayMemory.randomize(memory,random),parent.node(),nodes,random);
                nodes.add(memory);added.add(memory);available.add(new Source(memory,parent.shape()));functions.add(memory);
                continue;
            }
            int[] input=parent.shape();int channels=kind.equals("Conv1D")&&input.length==1?1:input[input.length-1];
            int rows=kind.equals("Conv1D")?input[0]:input.length==1?1:input[0];
            int taps=kind.equals("Conv1D")?3:1;
            int max=(int)Math.min(32,Math.min(262144L/rows,4_000_000L/((long)taps*channels+1)));
            if(max<1)throw new IllegalArgumentException("No legal width for "+kind+" on the current input.");
            List<Integer> widths=WIDTHS.stream().filter(w->w<=max).toList();
            int units=kind.equals("Conv2D")?2+random.nextInt(3):widths.isEmpty()?max:widths.get(random.nextInt(widths.size()));
            Engine.Node n=new Engine.Node(UUID.randomUUID().toString(),kind,0,0,units,"linear","",false,parent.node().id());
            n=place(n,parent.node(),nodes,random);
            HashSet<String> used=new HashSet<>();used.add(parent.node().id());
            String reward=pickFunction(functions,used,random,nodes),mutation=pickFunction(functions,used,random,nodes);
            n=n.learn(n.learning().reward(reward).mutation(mutation));
            nodes.add(n);added.add(n);
            int[] output=kind.equals("Conv2D")?new int[]{1024,units}:kind.equals("Dense")&&input.length==1?new int[]{units}:new int[]{rows,units};
            available.add(new Source(n,output));functions.add(n);
            if(!Engine.canWire(nodes,n.input(),n.id())||reward!=null&&!Engine.canLearningFunction(nodes,reward,n.id())||mutation!=null&&!Engine.canLearningFunction(nodes,mutation,n.id()))
                throw new IllegalStateException("Growth produced an invalid connection");
        }
        return new Result(List.copyOf(nodes),List.copyOf(added));
    }
    static String pickFunction(List<Engine.Node> functions,Set<String> used,Random random,List<Engine.Node> nodes){
        if(functions.isEmpty())return null;
        List<Engine.Node> unused=functions.stream().filter(n->!used.contains(n.id())).toList();
        List<Engine.Node> choices=unused.isEmpty()?functions:unused;
        // Favor existing file functions, but allow signals from earlier neural outputs.
        // All function sources have equal initial opportunity.
        Engine.Node source=null;double best=Double.POSITIVE_INFINITY;for(Engine.Node option:choices){double score=random.nextDouble()*4+GraphFixer.uses(option.id(),nodes);if(score<best){best=score;source=option;}}used.add(source.id());
        return source.kind().equals("Keflex")?source.id():Engine.signal(source.id());
    }
    static Engine.Node place(Engine.Node n,Engine.Node parent,List<Engine.Node> nodes,Random random){
        // Search concentric square rings around the parent, randomizing direction
        // within each ring. All eight directions have equal opportunity. Fill
        // local vacancies before moving outward; never jump to the right edge.
        final int spacing=215,jitter=12;
        for(int ring=1;ring<=nodes.size()+1;ring++){
            ArrayList<int[]> positions=new ArrayList<>();
            for(int d=-ring;d<=ring;d++){
                positions.add(new int[]{d,-ring});positions.add(new int[]{d,ring});
                if(d>-ring&&d<ring){positions.add(new int[]{-ring,d});positions.add(new int[]{ring,d});}
            }
            Collections.shuffle(positions,random);
            for(int[] offset:positions){
                int x=parent.x()+offset[0]*spacing+random.nextInt(2*jitter+1)-jitter;
                int y=parent.y()+offset[1]*spacing+random.nextInt(2*jitter+1)-jitter;
                if(free(x,y,nodes,n.width(),n.height()))return n.move(x,y);
            }
        }
        throw new IllegalStateException("No free position around parent");
    }
    static boolean free(int x,int y,List<Engine.Node> nodes){
        return free(x,y,nodes,154,153);}
    static boolean free(int x,int y,List<Engine.Node> nodes,int w,int h){for(Engine.Node n:nodes){int nw=n.width(),nh=n.height();if(x<n.x()+nw+30&&x+w+30>n.x()&&y<n.y()+nh+30&&y+h+30>n.y())return false;}return true;
    }
    static int[] shape(Engine.Node n,Map<String,Engine.Node> index,Map<String,int[]> cache,Set<String> visiting,int frames){
        if(n==null||!visiting.add(n.id()))return null;
        if(cache.containsKey(n.id())){visiting.remove(n.id());return cache.get(n.id());}
        int[] in=shape(index.get(n.input()),index,cache,visiting,frames);
        int[] out=switch(n.kind()){
            case "Microphone","Webcam","Sine","Audio Fit","Mixer","Repeat"->new int[]{frames};
            case "Delay"->in==null?new int[]{n.units()}:in;
            case "WAV"->n.input()==null?new int[]{frames}:in;
            case "File","Keflex"->new int[]{n.units()==0?frames:n.units()};
            case "Dense"->{if(in==null)yield null;if(!n.extraInputs().isEmpty()){boolean vectors=in.length==1;int rows=in.length==1?in[0]:in.length==3?in[0]*in[1]:in[0];for(String id:n.extraInputs()){int[] d=shape(index.get(id),index,cache,visiting,frames);if(d!=null){vectors&=d.length==1;rows=Math.max(rows,d.length==1?d[0]:d.length==3?d[0]*d[1]:d[0]);}}yield vectors?new int[]{n.units()}:new int[]{Math.min(rows,256),n.units()};}int[] dims=in.clone();dims[dims.length-1]=n.units();yield dims;}
            case "Conv1D"->in==null?null:new int[]{in[0],n.units()};case "Conv2D"->{var c=SurfaceArt.config(n);yield new int[]{c.height(),c.width(),n.units()};}
            case "GRU"->in==null?null:new int[]{n.units()};
            case "Audio Mix"->in==null?null:new int[]{in[0]};
            case "Self Sense"->new int[]{1,GraphEvolution.SENSE_SIZE};
            case "Mutation Vote"->new int[]{GraphEvolution.Mutation.values().length};
            case "RMS"->new int[]{1};
            case "Observe","Gain"->in;
            default->null;
        };
        visiting.remove(n.id());cache.put(n.id(),out);return out;
    }
}
