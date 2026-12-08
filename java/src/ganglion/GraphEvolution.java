package ganglion;

import java.util.*;
import java.io.IOException;

/** Global selection is a live experiment, not an immediate reward-function
 * comparison. Only same-shape rewires or new identity-initialized branches
 * are proposed; actual human interaction is observed after the change. */
final class GraphEvolution {
    static final int WINDOW=96;
    record Candidate(List<Engine.Node> nodes,Map<String,LinearLayer> weights,String description){}
    static boolean wins(GraphReward.Epoch baseline,GraphReward.Epoch candidate){
        return baseline.ticks()>=WINDOW&&candidate.ticks()>=WINDOW
            &&candidate.rate()>baseline.rate()+.005;
    }
    enum Mutation { CONDENSE, GROW, REWIRE, WEIGHTS, RATE, CADENCE }
    record Observation(long epoch,long ticks,double health,double interaction,double millis){
        double fitness(double budget){
            return health+interaction-.12*Math.log1p(Math.max(0,millis)/Math.max(1,budget));
        }
    }
    record Result(Mutation mutation,String description,String outcome,double delta){}
    static final String SENSOR="Self Sense", ACTUATOR="Mutation Vote";
    static final int SENSE_SIZE=8+2*Mutation.values().length;
    static float[] sense(GraphReward.Epoch age,Observation obs,int nodes,long parameters,double budget,float[] history){
        float[] v=new float[SENSE_SIZE];
        v[0]=(float)Math.min(1,Math.log1p(age.ticks())/12);
        v[1]=(float)obs.health();v[2]=(float)obs.interaction();
        v[3]=(float)Math.min(4,obs.millis()/Math.max(1,budget));
        v[4]=nodes/500f;v[5]=(float)Math.min(1,Math.log1p(parameters)/18);
        v[6]=(float)obs.fitness(budget);v[7]=obs.ticks()/(float)WINDOW;
        if(history!=null)System.arraycopy(history,0,v,8,Math.min(history.length,v.length-8));
        return v;
    }
    static float[] vote(float[] input){
        float[] out=new float[Mutation.values().length];
        if(input==null||input.length==0)return out;
        int[] count=new int[out.length];
        for(int i=0;i<input.length;i++)if(Float.isFinite(input[i])){
            int j=i%out.length;out[j]+=(float)Math.tanh(input[i]);count[j]++;
        }
        for(int j=0;j<out.length;j++)if(count[j]>0)out[j]/=count[j];
        return out;
    }
    static float[] votes(List<Engine.Node> nodes,Engine.Frame frame){
        float[] out=new float[Mutation.values().length];int count=0;
        for(var n:nodes)if(n.kind().equals(ACTUATOR)&&!frame.errors().containsKey(n.id())){
            float[] v=frame.values().get(n.id());if(v==null||v.length!=out.length)continue;
            for(int i=0;i<out.length;i++)if(Float.isFinite(v[i]))out[i]+=Math.max(-1,Math.min(1,v[i]));
            count++;
        }
        if(count>0)for(int i=0;i<out.length;i++)out[i]/=count;
        return out;
    }
    record Credit(Engine.Node controller,float[] input){}
    /** Capture a local single-row Dense controller's decision-time input.
     * Other graph circuits may vote but are not assumed to be differentiable. */
    static List<Credit> credits(List<Engine.Node> nodes,Engine.Frame frame){
        var index=GraphFixer.index(nodes);var credits=new ArrayList<Credit>();var seen=new HashSet<String>();
        for(var vote:nodes)if(vote.kind().equals(ACTUATOR)&&!frame.errors().containsKey(vote.id())){
            var n=index.get(vote.input());
            if(n==null||!n.kind().equals("Dense")||!n.learning().enabled()||!n.extraInputs().isEmpty()
                ||n.units()!=Mutation.values().length||!seen.add(n.id()))continue;
            var input=frame.values().get(n.input());var shape=frame.shapes().get(n.input());
            if(input==null||shape==null||shape.length!=2||shape[0]!=1||input.length>256)continue;
            credits.add(new Credit(n,input.clone()));
        }
        return List.copyOf(credits);
    }
    static boolean reinforce(LinearLayer layer,float[] input,Mutation action,double gain,double rate){
        if(layer==null||!layer.kind.equals("Dense")||layer.units!=Mutation.values().length||input.length!=layer.channels
            ||!Double.isFinite(gain)||!Double.isFinite(rate)||rate<=0)return false;
        double step=Math.min(.05,rate)*Math.max(-1,Math.min(1,gain));
        if(step==0)return false;
        for(float v:input)if(!Float.isFinite(v))return false;
        double norm=1;for(float v:input)norm+=(double)v*v;norm=Math.sqrt(norm);
        int column=action.ordinal();
        for(int i=0;i<input.length;i++){
            int j=i*layer.units+column;
            layer.weights[j]=(float)Math.max(-100,Math.min(100,layer.weights[j]+step*input[i]/norm));
        }
        int bias=layer.kernelSize+column;
        layer.weights[bias]=(float)Math.max(-100,Math.min(100,layer.weights[bias]+step/norm));
        return true;
    }
    /** Explore every available operator, then favor those that earned reward.
     * Unavailable mutations are counted too, so impossible operations do not
     * monopolize the next experiment. All decisions remain outside the graph. */
    static final class Policy {
        final EnumMap<Mutation,Integer> attempts=new EnumMap<>(Mutation.class);
        final EnumMap<Mutation,Double> gains=new EnumMap<>(Mutation.class);
        final ArrayDeque<Result> journal=new ArrayDeque<>();
        Mutation choose(boolean room,Random random){return choose(room,random,null);}
        Mutation choose(boolean room,Random random,float[] votes){
            Mutation best=null;double highest=Double.NEGATIVE_INFINITY;
            int total=attempts.values().stream().mapToInt(Integer::intValue).sum();
            for(Mutation m:Mutation.values()){
                if(!room&&m==Mutation.GROW)continue;
                int n=attempts.getOrDefault(m,0);
                double score=n==0?10+random.nextDouble():gains.getOrDefault(m,0.0)/n+
                    .12*Math.sqrt(Math.log(total+2.0)/n)+random.nextDouble()*.005;
                if(!room&&m==Mutation.CONDENSE)score+=.08;
                if(votes!=null&&m.ordinal()<votes.length&&Float.isFinite(votes[m.ordinal()]))score+=.25*Math.max(-1,Math.min(1,votes[m.ordinal()]));
                if(score>highest){highest=score;best=m;}
            }
            return best;
        }
        void record(Mutation m,String description,String outcome,double delta){
            double bounded=Double.isFinite(delta)?Math.max(-1,Math.min(1,delta)):-1;
            attempts.merge(m,1,Integer::sum);gains.merge(m,bounded,Double::sum);
            journal.addLast(new Result(m,description,outcome,bounded));
            while(journal.size()>100)journal.removeFirst();
        }
        String report(){
            StringBuilder b=new StringBuilder("Mutation results (project)\n");
            for(Mutation m:Mutation.values()){
                int n=attempts.getOrDefault(m,0);
                b.append(String.format(Locale.ROOT,"%s: %d attempts, mean gain %+.4f%n",m,n,n==0?0:gains.getOrDefault(m,0.0)/n));
            }
            b.append("\nRecent experiments\n");
            var it=journal.descendingIterator();while(it.hasNext()){
                var e=it.next();b.append(String.format(Locale.ROOT,"%s · %s · %s (%+.4f)%n",e.mutation(),e.description(),e.outcome(),e.delta()));
            }
            return b.toString();
        }
        float[] signals(){
            float[] v=new float[2*Mutation.values().length];
            for(Mutation m:Mutation.values()){
                int n=attempts.getOrDefault(m,0),i=m.ordinal()*2;
                v[i]=(float)Math.min(1,Math.log1p(n)/10);
                v[i+1]=n==0?0:(float)(gains.getOrDefault(m,0.0)/n);
            }
            return v;
        }
        void save(Properties p){
            for(Mutation m:Mutation.values()){
                p.setProperty("evolution."+m+".attempts",Integer.toString(attempts.getOrDefault(m,0)));
                p.setProperty("evolution."+m+".gain",Double.toString(gains.getOrDefault(m,0.0)));
            }
            p.setProperty("evolution.journal.size",Integer.toString(journal.size()));int i=0;
            for(Result e:journal){
                String k="evolution.journal."+i+++".";
                p.setProperty(k+"mutation",e.mutation().name());p.setProperty(k+"description",e.description());
                p.setProperty(k+"outcome",e.outcome());p.setProperty(k+"delta",Double.toString(e.delta()));
            }
        }
        void load(Properties p){
            clear();
            for(Mutation m:Mutation.values())try{
                int n=Integer.parseInt(p.getProperty("evolution."+m+".attempts","0"));
                double g=Double.parseDouble(p.getProperty("evolution."+m+".gain","0"));
                if(n>0&&n<1_000_000_000&&Double.isFinite(g)&&Math.abs(g)<=n){attempts.put(m,n);gains.put(m,g);}
            }catch(IllegalArgumentException ignored){}
            int size=0;try{size=Math.max(0,Math.min(100,Integer.parseInt(p.getProperty("evolution.journal.size","0"))));}catch(NumberFormatException ignored){}
            for(int i=0;i<size;i++)try{
                String k="evolution.journal."+i+".";
                Mutation m=Mutation.valueOf(p.getProperty(k+"mutation",""));
                double d=Double.parseDouble(p.getProperty(k+"delta","0"));
                if(Double.isFinite(d))journal.addLast(new Result(m,p.getProperty(k+"description",""),p.getProperty(k+"outcome",""),Math.max(-1,Math.min(1,d))));
            }catch(IllegalArgumentException ignored){}
        }
        void clear(){attempts.clear();gains.clear();journal.clear();}
    }
    static boolean wins(Observation baseline,Observation candidate,double budget){
        return baseline.ticks()>=WINDOW&&candidate.ticks()>=WINDOW
            &&candidate.health()+.005>=baseline.health()
            &&candidate.fitness(budget)>baseline.fitness(budget)+.002;
    }
    static Candidate propose(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,Set<String> protect,
                             Mutation mutation,Random random)throws IOException{
        if(mutation==Mutation.CONDENSE)return null;
        if(mutation==Mutation.WEIGHTS||mutation==Mutation.RATE||mutation==Mutation.CADENCE){
            var eligible=new ArrayList<Engine.Node>();
            for(var n:nodes)if(Engine.trainable(n.kind())&&n.learning().enabled()&&!protect.contains(n.id())
                &&!frame.errors().containsKey(n.id())&&weights.containsKey(n.id()))eligible.add(n);
            Collections.shuffle(eligible,random);
            for(var n:eligible){
                var l=n.learning();double rate=l.rate();int cadence=l.every();
                if(mutation==Mutation.WEIGHTS){
                    LinearLayer old=weights.get(n.id());float[] changed=old.weights.clone();
                    if(changed.length==0)continue;
                    int count=Math.min(128,changed.length),start=random.nextInt(changed.length-count+1);
                    for(int i=start;i<start+count;i++)changed[i]+=(float)(Math.max(-1,Math.min(1,random.nextGaussian()))*rate);
                    int[] shape=old.kind.equals("Conv2D")?new int[]{1,1,old.units}:new int[]{old.units};
                    var replacement=new LinearLayer(new LinearLayer.Spec(old.kind,old.channels,old.units,1,shape),changed);
                    return new Candidate(List.copyOf(nodes),Map.of(n.id(),replacement),"Explore delayed weight learning in "+n.kind());
                }
                if(mutation==Mutation.RATE)rate=Math.max(.0001,Math.min(1,rate*(random.nextBoolean()?1.5:1/1.5)));
                else cadence=Math.max(1,Math.min(1000,(int)Math.round(cadence*(random.nextBoolean()?1.5:1/1.5))));
                if(rate==l.rate()&&cadence==l.every())continue;
                var next=new ArrayList<>(nodes);next.set(next.indexOf(n),n.learn(l.config(true,rate,cadence)));
                return new Candidate(List.copyOf(next),Map.of(),String.format(Locale.ROOT,"%s %s: %.4f / %d ticks",mutation,n.kind(),rate,cadence));
            }
            return null;
        }
        return proposeStructure(nodes,weights,frame,protect,mutation==Mutation.GROW,mutation==Mutation.REWIRE,random);
    }
    static Candidate propose(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,Set<String> protect,
                             boolean grow,Random random)throws IOException{
        return proposeStructure(nodes,weights,frame,protect,grow,true,random);
    }
    private static Candidate proposeStructure(List<Engine.Node> nodes,Map<String,LinearLayer> weights,Engine.Frame frame,
                                               Set<String> protect,boolean grow,boolean rewire,Random random)throws IOException{
        var index=GraphFixer.index(nodes);var targets=new ArrayList<Engine.Node>();
        for(var n:nodes)if(Engine.trainable(n.kind())&&n.input()!=null&&n.extraInputs().isEmpty()
            &&!protect.contains(n.id())&&weights.containsKey(n.id())&&Engine.argumentRoot(n.id(),index)==null
            &&frame.values().containsKey(n.input())&&!frame.errors().containsKey(n.id()))targets.add(n);
        Collections.shuffle(targets,random);
        for(var n:targets){
            int[] shape=frame.shapes().get(n.input());if(shape==null)continue;
            if(grow&&nodes.size()<497&&shape.length>=2&&shape[shape.length-1]<=32&&(rewire?random.nextBoolean():true)){
                int c=shape[shape.length-1];float[] w=new float[(c+1)*c];
                for(int i=0;i<c;i++)w[i*c+i]=1;
                // A small perturbation gives the user a genuinely different
                // behavior while avoiding a randomly initialized bottleneck.
                w[random.nextInt(c*c)]+=(float)(random.nextGaussian()*.03);
                var inserted=new Engine.Node(UUID.randomUUID().toString(),"Dense",0,0,c,"linear","",false,n.input());
                inserted=GraphGrowth.place(inserted,n,nodes,random);
                var next=new ArrayList<Engine.Node>();for(var old:nodes)next.add(old.id().equals(n.id())?old.wire(inserted.id()):old);
                next.add(inserted);
                return new Candidate(GraphReward.install(next,random),Map.of(inserted.id(),GraphCondense.dense(c,c,w)),"Explore a new learned stage");
            }
            if(!rewire)continue;
            var alternatives=new ArrayList<Engine.Node>();
            for(var source:nodes)if(!source.id().equals(n.id())&&!source.id().equals(n.input())&&!GraphReward.mixer(source)
                &&Arrays.equals(shape,frame.shapes().get(source.id()))&&!frame.errors().containsKey(source.id())
                &&!Engine.dependsOn(source.id(),n.id(),index,new HashSet<>())&&Engine.canWire(nodes,source.id(),n.id())
                &&Engine.argumentRoot(source.id(),index)==null)alternatives.add(source);
            if(alternatives.isEmpty())continue;
            var source=alternatives.get(random.nextInt(alternatives.size()));
            var next=new ArrayList<Engine.Node>();for(var old:nodes)next.add(old.id().equals(n.id())?old.wire(source.id()):old);
            return new Candidate(GraphReward.install(next,random),Map.of(),"Explore alternative input wiring");
        }
        return null;
    }
}
