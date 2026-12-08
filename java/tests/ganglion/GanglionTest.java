package ganglion;

import java.util.*;
import java.nio.file.*;
import java.io.IOException;
public class GanglionTest {
    static void check(boolean c){if(!c)throw new AssertionError();}
    static Engine.Node node(String id,String kind,String input){return new Engine.Node(id,kind,0,0,32,"tanh","",false,input);}
    static void selfImprovement()throws Exception{
        int n=GraphEvolution.WINDOW;
        var base=new GraphEvolution.Observation(1,n,1,.2,50);
        check(GraphEvolution.wins(base,new GraphEvolution.Observation(2,n,1,.2,20),50));
        check(!GraphEvolution.wins(base,new GraphEvolution.Observation(2,n,1,.2,60),50));
        check(!GraphEvolution.wins(base,new GraphEvolution.Observation(2,n,.9,1,1),50));
        check(!GraphEvolution.wins(base,new GraphEvolution.Observation(2,n-1,1,1,1),50));
        var policy=new GraphEvolution.Policy();var random=new Random(4);
        var tried=EnumSet.noneOf(GraphEvolution.Mutation.class);
        for(int i=0;i<GraphEvolution.Mutation.values().length;i++){
            var m=policy.choose(true,random);check(tried.add(m));
            policy.record(m,"test","tested",m==GraphEvolution.Mutation.CONDENSE?.5:-.5);
        }
        check(policy.choose(true,random)==GraphEvolution.Mutation.CONDENSE);
        check(policy.choose(false,random)!=GraphEvolution.Mutation.GROW);
        Properties saved=new Properties();policy.save(saved);
        var restored=new GraphEvolution.Policy();restored.load(saved);
        check(Arrays.equals(policy.signals(),restored.signals()));
        check(policy.report().equals(restored.report()));
        var equal=new GraphEvolution.Policy();
        for(var m:GraphEvolution.Mutation.values())equal.record(m,"test","tested",0);
        float[] preferences=new float[GraphEvolution.Mutation.values().length];
        preferences[GraphEvolution.Mutation.REWIRE.ordinal()]=1;
        check(equal.choose(true,new Random(1),preferences)==GraphEvolution.Mutation.REWIRE);
        preferences[GraphEvolution.Mutation.GROW.ordinal()]=1;
        check(equal.choose(false,new Random(1),preferences)!=GraphEvolution.Mutation.GROW);
        float[] vote=GraphEvolution.vote(new float[]{100,-100,Float.NaN,0,0,0});
        check(vote[0]==1&&vote[1]==-1&&vote[2]==0);
        float[] sense=GraphEvolution.sense(new GraphReward.Epoch(1,100,100,10,110),base,20,1000,50,policy.signals());
        check(sense.length==GraphEvolution.SENSE_SIZE&&sense[1]==1&&sense[3]==1&&sense[7]==1);
        int actions=GraphEvolution.Mutation.values().length;
        var control=GraphCondense.dense(2,actions,new float[3*actions]);
        var action=GraphEvolution.Mutation.REWIRE;
        float[] context={1,.5f};
        check(GraphEvolution.reinforce(control,context,action,.5,.05));
        check(control.weights[action.ordinal()]>0&&control.weights[actions*2+action.ordinal()]>0);
        for(int i=0;i<control.weights.length;i++)if(i%actions!=action.ordinal())check(control.weights[i]==0);
        check(GraphEvolution.reinforce(control,context,action,-.5,.05));
        for(float w:control.weights)check(Math.abs(w)<1e-8);
        check(!GraphEvolution.reinforce(control,new float[]{Float.NaN,1},action,1,.05));
        var sensor=node("self","Self Sense",null);var actuator=node("vote","Mutation Vote","self");
        check(!Engine.canWire(List.of(sensor,actuator),"vote","self"));
        check(Engine.canWire(List.of(sensor,actuator),"self","vote"));
        check(!GraphFixer.required(sensor));
        try(Engine engine=new Engine()){
            engine.graph=List.of(sensor,actuator);
            engine.running=true;
            long deadline=System.nanoTime()+2_000_000_000L;
            while(engine.frame.ticks()==0&&System.nanoTime()<deadline)Thread.sleep(10);
            check(engine.frame.errors().isEmpty());
            check(engine.frame.values().get("self").length==GraphEvolution.SENSE_SIZE);
            check(engine.frame.values().get("vote").length==GraphEvolution.Mutation.values().length);
        }
        var ledger=new GraphReward.Ledger();
        var mic=node("mic","Microphone",null);
        var graph=List.of(mic);
        for(int i=0;i<n;i++)ledger.tick(graph,Map.of("mic",new float[]{0}),Map.of(),100);
        for(int i=0;i<n;i++)ledger.tick(graph,Map.of("mic",new float[]{.1f}),Map.of(),10);
        check(ledger.observation.ticks()==n&&Math.abs(ledger.observation.millis()-10)<1e-8);
        check(ledger.observation.interaction()>.9);
        long epoch=ledger.observation.epoch();ledger.reset();
        check(ledger.observation.ticks()==0&&ledger.observation.epoch()!=epoch);
        var layer=node("layer","Dense","mic").config(2,"linear","",false);
        var weights=GraphCondense.dense(2,2,new float[]{1,0,0,1,0,0});
        var f=new Engine.Frame(Map.of("mic",new float[]{.1f,.2f}),Map.of("mic",new int[]{1,2}),Map.of(),10,1);
        var original=List.of(mic,layer);
        var proposal=GraphEvolution.propose(original,Map.of("layer",weights),f,Set.of(),GraphEvolution.Mutation.WEIGHTS,random);
        check(proposal!=null&&proposal.nodes().equals(original)&&!Arrays.equals(weights.weights,proposal.weights().get("layer").weights));
        check(Arrays.equals(weights.weights,new float[]{1,0,0,1,0,0}));
        check(GraphEvolution.propose(original,Map.of("layer",weights),f,Set.of("layer"),GraphEvolution.Mutation.WEIGHTS,random)==null);
        var rate=GraphEvolution.propose(original,Map.of("layer",weights),f,Set.of(),GraphEvolution.Mutation.RATE,random);
        check(rate!=null&&rate.nodes().get(1).learning().rate()!=layer.learning().rate());
    }
    static void condensationAndHistory()throws Exception{
        var source=node("s","File",null).config(2,"linear","",false);
        var a=node("a","Dense","s").config(4,"linear","",false);
        var b=node("b","Dense","a").config(2,"linear","",false);
        var output=node("o","Observe","b");
        var la=GraphCondense.dense(2,4,new float[]{1,2,3,4,2,1,0,1,.1f,.2f,.3f,.4f});
        var lb=GraphCondense.dense(4,2,new float[]{1,0,2,1,0,1,1,2,.3f,.2f});
        var nodes=List.of(source,a,b,output);var weights=Map.of("a",la,"b",lb);
        var result=GraphCondense.attempt(nodes,weights,Set.of(),Set.of(),List.of(),.999,"Compute");
        check(result!=null&&result.removed().equals(Set.of("a"))&&result.after()<result.before());
        check(GraphFixer.index(result.nodes()).get("b").input().equals("s"));
        check(GraphCondense.attempt(nodes,weights,Set.of("a"),Set.of(),List.of(),.999,"Compute")==null);
        check(GraphCondense.attempt(nodes,weights,Set.of(),Set.of("a"),List.of(),.999,"Compute")==null);
        check(GraphCondense.attempt(List.of(source,a,b,output,node("other","Observe","a")),weights,Set.of(),Set.of(),List.of(),.999,"Compute")==null);
        for(String kind:List.of("Conv1D","Conv2D")){
            int taps=kind.equals("Conv1D")?3:9;
            float[] w=new float[(2*taps+1)*4];Random rng=new Random(3);for(int i=0;i<w.length;i++)w[i]=rng.nextFloat()-.5f;
            var conv=new LinearLayer(new LinearLayer.Spec(kind,2,4,1,new int[]{4}),w);
            var fused=new LinearLayer(new LinearLayer.Spec(kind,2,2,1,new int[]{2}),GraphCondense.fuse(conv,lb));
            check(GraphCondense.fusionScore(conv,lb,fused,new float[0])>.999);
        }
        var c=node("c","Dense","s").config(4,"linear","",false);
        var d=node("d","Dense","c").config(2,"linear","",false);
        var batch=GraphCondense.batch(List.of(source,a,b,output,c,d,node("out2","Observe","d")),
            Map.of("a",la,"b",lb,"c",la,"d",lb),Set.of(),Set.of(),List.of(),.999,"Nodes",8);
        check(batch!=null&&batch.removed().equals(Set.of("a","c"))&&batch.reductions()==2&&batch.savedParameters()>0);
        for(String kind:List.of("Conv1D","Conv2D")){
            int taps=kind.equals("Conv1D")?3:9;
            float[] w=new float[(2*taps+1)*3];Random rng=new Random(31);
            for(int i=0;i<w.length;i+=3){w[i]=rng.nextFloat();w[i+1]=rng.nextFloat();w[i+2]=0;}
            float[] v=new float[(3*taps+1)*2];for(int i=0;i<v.length;i++)v[i]=rng.nextFloat()-.5f;
            var first=new LinearLayer(new LinearLayer.Spec(kind,2,3,1,new int[]{3}),w);
            var second=new LinearLayer(new LinearLayer.Spec(kind,3,2,1,new int[]{2}),v);
            var narrowed=GraphCondense.kernelNarrow(first,second);
            check(narrowed!=null&&narrowed[0].units==2&&narrowed[1].channels==2);
            check(GraphCondense.kernelScore(first,second,narrowed,new float[0])>.999);
            var an=node("ca",kind,"s").config(3,"linear","",false);
            var bn=node("cb",kind,"ca").config(2,"linear","",false);
            var reduction=GraphCondense.attempt(List.of(source,an,bn,node("co","Observe","cb")),Map.of("ca",first,"cb",second),Set.of(),Set.of(),List.of(),.999,"Compute");
            check(reduction!=null&&reduction.weights().get("ca").units==2&&reduction.after()<reduction.before());
        }
        var identity=node("identity","Dense","s").config(2,"linear","",false);
        var eye=GraphCondense.dense(2,2,new float[]{1,0,0,1,0,0});
        var constant=GraphCondense.dense(2,2,new float[]{0,0,0,0,.5f,.5f});
        var out=node("out","Observe","identity");
        var bypass=GraphCondense.prune(List.of(source,identity,out),Map.of("identity",eye),Set.of(),Set.of(),List.of(),.999,true);
        check(bypass!=null&&bypass.removed().equals(Set.of("identity"))&&GraphFixer.index(bypass.nodes()).get("out").input().equals("s"));
        check(GraphCondense.prune(List.of(source,identity,out),Map.of("identity",constant),Set.of(),Set.of(),List.of(),.999,true)==null);
        check(GraphCondense.prune(List.of(source,identity,out),Map.of("identity",eye),Set.of(),Set.of("identity"),List.of(),.999,true)==null);
        var dead=node("dead","Dense","s").config(2,"linear","",false);
        var deadGraph=List.of(source,out.wire("s"),dead);
        check(GraphCondense.prune(deadGraph,Map.of("dead",constant),Set.of(),Set.of(),List.of(),.999,false)==null);
        check(GraphCondense.prune(deadGraph,Map.of("dead",constant),Set.of(),Set.of(),List.of(),.999,true).removed().equals(Set.of("dead")));
        check(GraphCondense.prune(List.of(source,dead),Map.of("dead",constant),Set.of(),Set.of(),List.of(),.999,true)==null);
        check(GraphCondense.prune(deadGraph,Map.of("dead",constant),Set.of(),Set.of("dead"),List.of(),.999,true)==null);
        check(Ganglion.automaticScope(nodes,0).isEmpty());
        var big=new ArrayList<Engine.Node>();
        for(int i=0;i<50;i++)big.add(node("auto"+i,"Dense",i==0?null:"auto"+(i-1)));
        check(Ganglion.automaticScope(big,12).containsAll(Set.of("auto11","auto12","auto23")));
        check(Ganglion.automaticScope(big,12).size()==13);
        for(String kind:List.of("Dense","Conv1D","Conv2D")){
            int taps=kind.equals("Dense")?1:kind.equals("Conv1D")?3:9;
            int inputs=8,outputs=8,features=inputs*taps;
            float[] w=new float[(features+1)*outputs];
            for(int i=0;i<features;i++)for(int j=0;j<outputs;j++)w[i*outputs+j]=(i%7-3)*(j+1)*.01f;
            for(int j=0;j<outputs;j++)w[features*outputs+j]=j*.1f;
            var teacher=new LinearLayer(new LinearLayer.Spec(kind,inputs,outputs,1,new int[]{outputs}),w);
            var factor=GraphFactor.factor(teacher,new float[0],.999);
            check(factor!=null&&factor.first().units==1&&factor.after()<factor.before()&&factor.score()>=.999);
            var src=node("fs","File",null).config(inputs,"linear","",false);
            var organ=node("organ",kind,"fs").config(outputs,"linear","",false);
            var sink=node("sink","Observe","organ");
            var graph=List.of(src,organ,sink);
            var proposal=GraphFactor.attempt(graph,Map.of("organ",teacher),Set.of(),Set.of(),List.of(),.999);
            check(proposal!=null&&proposal.nodes().size()==4&&proposal.weights().get("organ").units==outputs);
            var rewritten=GraphFixer.index(proposal.nodes());
            check(rewritten.get("sink").input().equals("organ")&&rewritten.get("organ").kind().equals("Dense"));
            check(!rewritten.get(rewritten.get("organ").input()).learning().enabled());
            check(GraphFactor.attempt(graph,Map.of("organ",teacher),Set.of(),Set.of("organ"),List.of(),.999)==null);
            var factoredBatch=GraphCondense.batch(graph,Map.of("organ",teacher),Set.of(),Set.of(),List.of(),.999,"Compute",1);
            check(factoredBatch!=null&&factoredBatch.savedParameters()>0&&factoredBatch.savedOps()>0);
            // Evaluate the actual graph path, including the Conv2D spatial packing.
            try(Engine engine=new Engine()){
                float[] input=new float[128];for(int i=0;i<input.length;i++)input[i]=(float)Math.sin(i);
                Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();Map<String,String> errors=new HashMap<>();
                int[] dims=kind.equals("Conv2D")?new int[]{4,4,8}:new int[]{16,8};
                var actualOrgan=organ.learn(organ.learning().config(false,.01,5));
                if(kind.equals("Conv2D")){
                    var cfg=new SurfaceArt.Config(4,4,SurfaceArt.Mode.RGB,SurfaceArt.Range.AUTO,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false);
                    actualOrgan=actualOrgan.config(outputs,"linear",cfg.encode(),false);
                }
                var actualGraph=List.of(src,actualOrgan,sink);
                engine.localLayers.put("organ",teacher);
                values.put("fs",input);shapes.put("fs",dims);
                float[] before=engine.evaluate(sink,GraphFixer.index(actualGraph),values,shapes,errors,new HashSet<>());
                int[] beforeShape=shapes.get("sink");
                check(before!=null&&errors.isEmpty());
                var rewrite=GraphFactor.attempt(actualGraph,Map.of("organ",teacher),Set.of(),Set.of(),List.of(),.999);
                engine.localLayers.putAll(rewrite.weights());
                values.clear();shapes.clear();errors.clear();values.put("fs",input);shapes.put("fs",dims);
                float[] after=engine.evaluate(sink,GraphFixer.index(rewrite.nodes()),values,shapes,errors,new HashSet<>());
                check(after!=null&&errors.isEmpty()&&Arrays.equals(beforeShape,shapes.get("sink"))&&GraphFactor.score(before,after,outputs)>.999);
            }
        }
        float[] independent=new float[72];for(int i=0;i<8;i++)independent[i*8+i]=1;
        check(GraphFactor.factor(GraphCondense.dense(8,8,independent),new float[0],.999)==null);
        // Replay a real recorded block through the changed region. Test
        // numerical and shape validation independently of noisy wall clocks.
        var signal=new float[256];for(int i=0;i<signal.length;i++)signal[i]=(float)Math.sin(i*.3);
        var recorded=new Engine.Frame(Map.of("s",signal),Map.of("s",new int[]{128,2}),Map.of(),10,1);
        var replayBatch=GraphCondense.batch(nodes,weights,Set.of(),Set.of(),List.of(),.999,"Nodes",1);
        var replay=GraphRace.plan(nodes,weights,replayBatch,recorded);
        check(GraphRace.validate(replay)>.999);
        check(replay.before().work>replay.after().work);
        var report=GraphRace.compare(nodes,weights,replayBatch,recorded,.999);
        check(report.similarity()>.999&&report.beforeMs()>0&&report.afterMs()>0);
        check(GraphRace.faster(10,8)&&!GraphRace.faster(10,9.8)&&!GraphRace.faster(0,0)&&!GraphRace.faster(.001,.0001));
        var missing=new Engine.Frame(Map.of(),Map.of(),Map.of(),0,0);
        check(!GraphRace.compare(nodes,weights,replayBatch,missing,.999).accepted());
        // A bad replacement must be rejected even when its arithmetic is cheap.
        var wrong=GraphCondense.dense(2,2,new float[6]);
        var badBatch=new GraphCondense.Batch(replayBatch.nodes(),Map.of("b",wrong),Set.of("a"),12,12,1,1);
        check(!GraphRace.compare(nodes,weights,badBatch,recorded,.999).accepted());
        // Actual boundary shape mismatch: a vector cannot be replaced with a
        // sequence simply because the same values can be reconstructed.
        var vframe=new Engine.Frame(Map.of("s",new float[]{1,2}),Map.of("s",new int[]{2}),Map.of(),10,1);
        var identityBatch=GraphCondense.batch(List.of(source,identity,out),Map.of("identity",eye),Set.of(),Set.of(),List.of(),.999,"Compute",1);
        check(identityBatch!=null&&GraphRace.validate(GraphRace.plan(List.of(source,identity,out),Map.of("identity",eye),identityBatch,vframe))>.999);
        var rewarded=GraphReward.install(nodes,new Random(4));
        var rewardedIndex=GraphFixer.index(rewarded);
        check(rewarded.size()==nodes.size()+3);
        for(var n:rewarded)if(Engine.trainable(n.kind())){
            var bus=rewardedIndex.get(Engine.refNode(n.learning().reward()));
            check(GraphReward.mixer(bus)&&rewardedIndex.get(bus.input()).kind().equals("Microphone"));
        }
        check(GraphReward.install(rewarded,new Random(5)).equals(rewarded));
        var mic=rewarded.stream().filter(n->n.kind().equals("Microphone")).findFirst().orElseThrow();
        var ledger=new GraphReward.Ledger();
        for(int i=0;i<96;i++)ledger.tick(rewarded,Map.of(mic.id(),new float[]{.1f,-.1f}),Map.of());
        var epoch=ledger.current;check(epoch.ticks()==96&&epoch.healthy()==96&&epoch.total()>96);
        ledger.tick(rewarded.stream().map(n->n.move(n.x()+1,n.y())).toList(),Map.of(),Map.of());
        check(ledger.current.id()==epoch.id()&&ledger.current.ticks()==97);
        ledger.tick(nodes,Map.of(),Map.of());check(ledger.current.ticks()==1);
        check(GraphEvolution.wins(new GraphReward.Epoch(1,96,96,0,96),epoch));
        check(!GraphEvolution.wins(epoch,epoch));
        var retainedReward=GraphReward.install(List.of(source,a.learn(a.learning().reward(Engine.signal("s"))),b,output),new Random(4));
        var ri=GraphFixer.index(retainedReward);
        check(ri.get(Engine.refNode(ri.get("a").learning().reward())).extraInputs().contains("s"));
        check(GraphCondense.plain(rewardedIndex.get("a"),rewardedIndex));
        check(GraphHistory.layoutOnly(nodes,List.of(source,a.move(10,12),b,output)));
        check(!GraphHistory.layoutOnly(nodes,List.of(source,b,output)));
        try(Engine engine=new Engine()){
            engine.graph=nodes;engine.localLayers.putAll(weights);
            var checkpoint=GraphHistory.capture(engine);
            float old=la.weights[0];la.weights[0]=999;engine.localLayers.clear();
            GraphHistory.restore(engine,checkpoint);
            check(engine.localLayers.get("a").weights[0]==old);checkpoint.close();
        }
        float[] samples=new float[64];for(int i=0;i<64;i++)samples[i]=(float)Math.sin(i);
        var wide=GraphCondense.dense(2,3,new float[]{1,2,0,3,4,0,0,0,0});
        var next=GraphCondense.dense(3,1,new float[]{1,2,0,.5f});
        var narrow=GraphCondense.narrow(wide,next,samples);
        check(narrow!=null&&narrow[0].units==2&&GraphCondense.similarity(GraphCondense.eval(GraphCondense.eval(samples,2,wide),3,next),GraphCondense.eval(GraphCondense.eval(samples,2,narrow[0]),2,narrow[1]))>.999);
    }
    static void environment()throws Exception{
        Path root=Files.createTempDirectory("ganglion-venv");
        try{
            try{Engine.detectPython(root,"");throw new AssertionError("system fallback");}catch(IOException expected){}
            Path custom=root.resolve("my-python");Files.createDirectories(custom.resolve("Scripts"));Files.writeString(custom.resolve("pyvenv.cfg"),"home = test");Path exe=Files.createFile(custom.resolve("Scripts/python.exe"));
            check(Engine.detectPython(root,"").equals(exe));check(Engine.detectPython(root,"my-python").equals(exe));check(Engine.detectPython(root,exe.toString()).equals(exe));
            Path standard=root.resolve(".venv");Files.createDirectories(standard.resolve("Scripts"));Files.writeString(standard.resolve("pyvenv.cfg"),"home = test");Path preferred=Files.createFile(standard.resolve("Scripts/python.exe"));check(Engine.detectPython(root,"").equals(preferred));
            try{Engine.detectPython(root,"python");throw new AssertionError("bad override");}catch(IOException expected){}
        }finally{try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
    static void streamingAudio()throws Exception{
        Path dir=Files.createTempDirectory("ganglion-stream"),path=dir.resolve("large.wav");
        try{
            byte[] chunk=new byte[48000*2];for(int i=0;i<chunk.length;i+=2){chunk[i]=0;chunk[i+1]=32;}
            try(AudioOutput.WavWriter writer=new AudioOutput.WavWriter(path)){
                for(int i=0;i<180;i++)writer.append(chunk);
            }
            check(Files.size(path)>16L*1024*1024);
            try(AudioFile stream=new AudioFile(path.toString(),"","")){
                float[] window=stream.next(512,100);check(window.length==512);check(window[0]==.25f);
                check(stream.block.length==4800);check(stream.monitor(100).length==9600);
                check(stream.next(8192,100)[0]==.25f);
            }
            Path small=dir.resolve("small.wav");
            try(AudioOutput.WavWriter writer=new AudioOutput.WavWriter(small)){writer.append(new byte[]{0,32,0,64});}
            try(AudioFile stream=new AudioFile(small.toString(),"","")){float[] x=stream.next(4,10);check(Arrays.equals(x,new float[]{.25f,.5f,.25f,.5f}));}
        }finally{try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
    static void resilientMixer()throws Exception{
        var good=node("good","Sine",null).move(0,0);
        var bad=node("bad","File",null).move(0,100);
        var arg=node("arg","Function Input",null).move(0,200);
        var helper=node("helper","RMS","arg").move(0,300);
        var broken=node("broken","Dense",null).move(0,400);
        var mix=node("mix","Mixer","bad").extras(List.of("helper","good")).move(250,0);
        var obs=node("obs","Observe","mix");
        try(Engine engine=new Engine()){
            engine.activeFrames=4;
            Map<String,Engine.Node> index=GraphFixer.index(List.of(good,bad,arg,helper,mix,obs));
            Map<String,float[]> values=new HashMap<>();values.put("good",new float[]{.6f,.6f,.6f,.6f});
            Map<String,int[]> shapes=new HashMap<>();shapes.put("good",new int[]{4});
            Map<String,String> errors=new HashMap<>();
            float[] result=engine.evaluate(obs,index,values,shapes,errors,new HashSet<>());
            check(result!=null&&result.length==4&&Math.abs(result[0]-.6)<1e-6);
            check(!errors.containsKey("mix")&&!errors.containsKey("obs")&&engine.audioStamps.containsKey("obs"));
            check(engine.mixerWarnings.get("mix").contains("1 / 3"));
            check(errors.containsKey("bad")&&errors.containsKey("helper"));
            values.clear();shapes.clear();errors.clear();
            var empty=mix.wire("bad").extras(List.of("helper"));
            index.put("mix",empty);
            check(engine.evaluate(empty,index,values,shapes,errors,new HashSet<>())==null&&errors.get("mix").contains("No usable mixer inputs"));
            values.clear();shapes.clear();errors.clear();values.put("good",new float[]{.5f});shapes.put("good",new int[]{1});
            var extraOnly=mix.wire(null).extras(List.of("good"));index.put("mix",extraOnly);
            engine.activeFrames=4800;
            float[] recovered=engine.evaluate(extraOnly,index,values,shapes,errors,new HashSet<>());
            check(recovered!=null&&recovered[0]>0&&recovered[0]<.5f&&recovered[4799]==.5f);
        }
        var fixed=GraphFixer.fix(List.of(good,bad,arg,helper,mix,obs),false,Set.of());
        var m=GraphFixer.index(fixed.nodes()).get("mix");
        check(m.input().equals("good")&&m.extraInputs().isEmpty());
        check(GraphFixer.fix(fixed.nodes()).removed()==0);
        var other=node("other","Sine",null).move(0,400);
        var clean=GraphFixer.fix(List.of(good,other,arg,helper,node("mix","Mixer",null).move(250,400)),false,Set.of("other"));
        var cleanMix=GraphFixer.index(clean.nodes()).get("mix");
        check(cleanMix.input().equals("good")&&cleanMix.extraInputs().isEmpty());
        var only=GraphFixer.fix(List.of(arg,helper,node("mix","Mixer",null)));
        check(GraphFixer.index(only.nodes()).get("mix").input()==null);
        var already=GraphFixer.fix(List.of(good,other,mix.wire("other").extras(List.of("good"))),false,Set.of("other"));
        check(GraphFixer.index(already.nodes()).get("mix").input().equals("other"));
        check(already.issues().stream().anyMatch(x->x.node().equals("mix")&&x.message().contains("failed in the last frame")));
    }
    static void activityMixing(){
        int frames=4800;
        float[] active=new float[frames],silent=new float[frames],negative=new float[frames],quiet=new float[frames];
        Arrays.fill(active,.6f);Arrays.fill(negative,-.6f);Arrays.fill(quiet,1e-6f);
        var mixer=new ActivityMixer();
        var first=mixer.begin(frames);first.add("active",active);
        for(int i=0;i<10;i++)first.add("silent"+i,silent);
        first.add("quiet",quiet);first.add("failed",null);
        float[] out=first.finish();
        for(float x:out)check(Math.abs(x-.6f)<1e-6);
        var wake=mixer.begin(frames);wake.add("active",active);wake.add("silent0",negative);
        out=wake.finish();check(out[0]>.59f&&Math.abs(out[frames-1])<1e-6);
        var sleep=mixer.begin(frames);sleep.add("active",active);sleep.add("silent0",silent);
        out=sleep.finish();check(out[0]>.29f&&out[0]<.31f&&out[frames-1]>out[0]&&out[frames-1]<.6f);
        var settle=mixer.begin(frames);settle.add("active",active);settle.add("silent0",silent);
        out=settle.finish();check(Math.abs(out[frames-1]-.6f)<1e-6);
        var allSilent=new ActivityMixer().begin(frames);allSilent.add("x",silent);allSilent.add("y",silent);
        for(float x:allSilent.finish())check(x==0);
        var quietMix=new ActivityMixer().begin(frames);float[] low=new float[frames];Arrays.fill(low,.002f);quietMix.add("x",low);
        for(float x:quietMix.finish())check(Math.abs(x-.002f)<1e-8);
        var duplicate=new ActivityMixer().begin(frames);duplicate.add("x",active);duplicate.add("x",active);duplicate.add("y",negative);
        check(Math.abs(duplicate.finish()[0]-.2f)<1e-6);
    }
    static void autoSonifyingMixer()throws Exception{
        Engine.Node a=node("a","Dense",null),b=node("b","Conv1D",null),c=node("c","Microphone",null);
        Engine.Node mix=node("mix","Mixer","a").extras(List.of("b","c")),observer=node("out","Observe","mix");
        try(Engine engine=new Engine()){
            engine.activeFrames=4;
            Map<String,Engine.Node> graph=Map.of("a",a,"b",b,"c",c,"mix",mix,"out",observer);
            Map<String,float[]> values=new HashMap<>();
            values.put("a",new float[]{-1,1});values.put("b",new float[]{0,0,1,1});values.put("c",new float[]{.25f,.25f,.25f,.25f});
            Map<String,int[]> shapes=new HashMap<>();shapes.put("a",new int[]{2});shapes.put("b",new int[]{2,2});shapes.put("c",new int[]{4});
            engine.audioStamps.put("c",engine.currentStamp(4));
            Map<String,String> errors=new HashMap<>();
            float[] result=engine.evaluate(observer,graph,values,shapes,errors,new HashSet<>());
            check(errors.isEmpty()&&result.length==4);
            float[] expected=Engine.mix(List.of(new float[]{-1,-1f/3,1f/3,1},new float[]{0,1f/3,2f/3,1},values.get("c")));
            for(int i=0;i<4;i++)check(Math.abs(expected[i]-result[i])<1e-6);
            check(engine.audioStamps.get("mix").frames()==4&&engine.audioStamps.get("out").frames()==4);
            check(AudioOutput.packet(result,shapes.get("out"),engine.audioStamps.get("out")).length==8);
            check(Arrays.equals(values.get("a"),new float[]{-1,1}));
            check(SampleStream.sonify(values.get("c"),new int[]{4},4)==values.get("c"));
            check(Arrays.equals(SampleStream.sonify(new float[]{.5f},new int[]{1},4),new float[]{.5f,.5f,.5f,.5f}));
        }
    }
    static void multiInput()throws Exception{
        Engine.Node a=node("a","Sine",null).config(2,"linear","",false),b=node("b","Sine",null).config(3,"linear","",false);
        Engine.Node merge=node("m","Concatenate","a").extras(List.of("b","a"));
        try(Engine runtime=new Engine()){
            Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();Map<String,String> errors=new HashMap<>();
            float[] out=runtime.evaluate(merge,Map.of("a",a,"b",b,"m",merge),values,shapes,errors,new HashSet<>());
            check(out.length==7);check(out[0]==out[5]&&out[1]==out[6]);check(!Engine.canWire(List.of(a,b,merge),"m","a"));
        }
        var generator=new RandomGraph(new Random(3)::nextDouble);
        var patch=generator.generate(new RandomGraph.Options(3,40,40,true,"Microphone"),List.of(node("mic1","Microphone",null),node("mic2","Microphone",null)));
        check(patch.nodes().stream().anyMatch(n->n.kind().equals("Mixer")&&!n.extraInputs().isEmpty()));
        check(patch.nodes().stream().noneMatch(n->Set.of("Gain","Concatenate","Activation","Keflex").contains(n.kind())));
        Path path=Files.createTempFile("ganglion-raw",".bin");
        try{Files.write(path,new byte[]{0,(byte)255});try(RawFile f=new RawFile(path.toString())){check(Arrays.equals(f.next(5),new float[]{-1,1,-1,1,-1}));}}finally{Files.delete(path);}
    }
    static void recoveryArchive()throws Exception{
        Path dir=Files.createTempDirectory("ganglion-recovery");
        try{
            Recovery recovery=new Recovery(dir.resolve("recovery"));
            check(!recovery.available());
            var source=node("s","Sine",null).move(-100,55);
            var observer=node("o","Observe","s").move(400,900);
            List<Engine.Node> nodes=List.of(source,observer);
            Properties p=Ganglion.graphProperties(nodes,100,null);p.setProperty("view.zoom",".8");p.setProperty("view.x","90");p.setProperty("view.y","-30");p.setProperty("selected.index","1");
            recovery.saveLayout(p,nodes);check(recovery.available());recovery.checkpoint(p,nodes,null,Set.of());
            Properties changed=Ganglion.graphProperties(List.of(source.move(500,-222),observer),100,null);changed.setProperty("view.zoom",".6");
            recovery.saveLayout(changed,List.of(source.move(500,-222),observer));
            var saved=recovery.read();check(Recovery.compatible(saved.graph(),GraphArchive.readGraph(recovery.weights)));
            var loaded=Ganglion.decodeGraph(saved.graph());check(loaded.nodes().get(0).x()==500&&loaded.nodes().get(0).y()==-222);
            check(loaded.nodes().get(1).input().equals(loaded.nodes().get(0).id()));
            Properties different=Ganglion.graphProperties(List.of(source,observer.wire(null)),100,null);
            check(!Recovery.compatible(different,GraphArchive.readGraph(recovery.weights)));
            recovery.saveLayout(different,List.of(source,observer.wire(null)));check(recovery.read().weightSource()==null);
            Files.writeString(recovery.weights,"invalid checkpoint");check(recovery.read().weightSource()==null);
            check(Ganglion.decodeGraph(recovery.read().graph()).nodes().size()==2);
            String stable=UUID.randomUUID().toString();var stableNode=node(stable,"Sine",null);
            Properties stableGraph=Ganglion.graphProperties(List.of(stableNode),100,null);
            check(Ganglion.decodeGraph(stableGraph,true).nodes().get(0).id().equals(stable));
            check(!Ganglion.decodeGraph(stableGraph).nodes().get(0).id().equals(stable));
        }finally{GraphArchive.removeTree(dir);}
    }
    static void projectArchive()throws Exception{
        Path dir=Files.createTempDirectory("ganglion-project"),path=dir.resolve("test.ganglion");
        try{
            Properties p=new Properties();p.setProperty("count","0");p.setProperty("interval","100");
            var result=GraphArchive.save(path,p,List.of(),null,Set.of());check(result.weights()==0);
            check(GraphArchive.zipped(path));check(Ganglion.decodeGraph(GraphArchive.readGraph(path)).nodes().isEmpty());
            check(GraphArchive.restore(path,p,List.of(),"","")==null);
            Path old=dir.resolve("old.properties");try(var out=Files.newOutputStream(old)){p.store(out,"old");}
            check(Ganglion.decodeGraph(GraphArchive.readGraph(old)).interval()==100);
            check(GraphArchive.compatible(node("d","Dense",null),"Dense,32,linear,512"));
            Engine.Node source=node("s","Sine",null).move(-135,987),dense=node("d","Dense","s").move(310,-64),out=node("o","Observe","d").move(1600,239);
            List<Engine.Node> arranged=List.of(source,dense,out);
            Properties layout=Ganglion.graphProperties(arranged,100,null);
            layout.setProperty("view.zoom","0.75");layout.setProperty("view.x","-150.5");layout.setProperty("view.y","320");
            layout.setProperty("1.weightKey","stale");
            byte[] original=Files.readAllBytes(path);
            Path recovery=GraphArchive.rescueLayout(path,layout,arranged);
            check(Arrays.equals(original,Files.readAllBytes(path)));
            Properties recovered=GraphArchive.readGraph(recovery);
            check("layout-only".equals(recovered.getProperty("checkpointMode"))&&!recovered.containsKey("1.weightKey"));
            var restored=Ganglion.decodeGraph(recovered).nodes();
            for(int i=0;i<arranged.size();i++){check(arranged.get(i).x()==restored.get(i).x());check(arranged.get(i).y()==restored.get(i).y());}
            check(restored.get(1).input().equals(restored.get(0).id()));
            check(restored.get(2).input().equals(restored.get(1).id()));
            check(Arrays.equals(Ganglion.savedView(recovered),new double[]{.75,-150.5,320}));
            check(GraphArchive.restore(recovery,recovered,restored,"","")==null);
            check(GraphArchive.explanation(new IOException("outer",new IOException("ValueError: unknown request"))).contains("forbanTearny"));
        }finally{GraphArchive.removeTree(dir);}
    }
    static void mixerOutputRouting()throws Exception{
        var a=node("a","Mixer",null).config(32,"linear",OutputDevices.DEFAULT,false);
        var b=node("b","Mixer",null).config(32,"linear",OutputDevices.DEFAULT,false);
        var c=node("c","Mixer",null).config(32,"linear","other-device",false);
        var d=node("d","Mixer",null);
        var routes=MixerOutputs.routes(List.of(a,b,c,d,node("mic","Microphone",null)));
        check(routes.size()==2&&routes.get(0).nodes().equals(List.of("a","b"))&&routes.get(1).nodes().equals(List.of("c")));
        var saved=Ganglion.decodeGraph(Ganglion.graphProperties(List.of(a,b,c,d),100,null));
        check(saved.nodes().stream().map(Engine.Node::file).toList().equals(List.of(OutputDevices.DEFAULT,OutputDevices.DEFAULT,"other-device","")));
        check(OutputDevices.resolve(OutputDevices.DEFAULT,List.of(OutputDevices.OFF,OutputDevices.SYSTEM)).equals(OutputDevices.SYSTEM));
        try{OutputDevices.resolve("absent",List.of(OutputDevices.SYSTEM));throw new AssertionError("Missing output silently fell back");}catch(IOException expected){}
        byte[] pcm=AudioOutput.nativePcm(new float[]{.25f,-.5f});
        var stereo=new OutputDevices.Converter(new javax.sound.sampled.AudioFormat(48000,16,2,true,false));
        check(Arrays.equals(stereo.convert(pcm,0,pcm.length),new byte[]{0,32,0,32,0,(byte)192,0,(byte)192}));
        var converter=new OutputDevices.Converter(new javax.sound.sampled.AudioFormat(44100,16,2,true,false));
        int bytes=0;for(int i=0;i<100;i++)bytes+=converter.convert(new byte[960],0,960).length;
        check(bytes==44100*4);
        check(Ganglion.outputSelector("missing").getItemAt(Ganglion.outputSelector("missing").getItemCount()-1).id().equals("missing"));
    }
    static void playbackPacing()throws Exception{
        var queue=new AudioOutput.PlaybackQueue();
        byte[] first=new byte[9600],second=new byte[9600],third=new byte[9600];
        check(queue.canAccept(4800));queue.add(first);
        check(queue.canAccept(4800));queue.add(second);
        check(!queue.canAccept(4800)&&queue.pendingFrames==9600);
        check(queue.take()==first&&!queue.canAccept(4800)); // in-flight audio still counts
        queue.written(4800);check(queue.canAccept(4800));queue.add(third);
        queue.written(4800);check(queue.take()==second);queue.written(second.length);
        check(queue.take()==third);queue.written(third.length);
        check(queue.pendingFrames==0&&queue.packets.isEmpty());
        byte[] large=new byte[480000];check(queue.canAccept(240000));queue.add(large);
        check(!queue.canAccept(240000));check(queue.take()==large);queue.written(large.length);
        check(queue.canAccept(240000));queue.clear();
        try(Engine engine=new Engine()){
            check(engine.audio.ready(4800)); // no listener, no pacing
        }
    }
    static void audioFileNodes()throws Exception{
        Path dir=Files.createTempDirectory("ganglion-audio-source");
        try(Engine engine=new Engine()){
            Path path=dir.resolve("sample.wav");
            try(var writer=new AudioOutput.WavWriter(path)){writer.append(AudioOutput.nativePcm(new float[]{.25f,-.5f,.75f,0}));}
            var source=node("file","WAV",null).config(4800,"linear",path.toString(),false);
            var gain=node("gain","Gain","file").config(100,"linear","",false);
            var repeat=RepeatMemory.configure(node("repeat","Repeat","gain"),new RepeatMemory.Config(1,2));
            var delay=node("delay","Delay","file");
            var graph=List.of(source,gain,repeat,delay);
            var index=GraphFixer.index(graph);
            engine.activeFrames=48;engine.delayMemory.prepare(graph,100,0);
            Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();Map<String,String> errors=new HashMap<>();
            check(Arrays.equals(engine.evaluate(repeat,index,values,shapes,errors,new HashSet<>()),new float[48]));
            check(values.get("file")[0]==.25f&&values.get("file")[1]==-.5f&&values.get("file")[4]==.25f);
            check(engine.audioStamps.containsKey("file")&&engine.audioStamps.containsKey("repeat"));
            engine.delayMemory.commit(0,values,shapes,engine.audioStamps);engine.ticks=1;
            values.clear();shapes.clear();
            check(engine.evaluate(delay,index,values,shapes,errors,new HashSet<>())[2]==.75f);
            check(engine.evaluate(repeat,index,values,shapes,errors,new HashSet<>())[2]==.75f&&errors.isEmpty());
            var saved=Ganglion.decodeGraph(Ganglion.graphProperties(graph,100,null));
            check(saved.nodes().get(0).file().equals(path.toString()));
            var patch=new RandomGraph(new Random(7)::nextDouble).generate(new RandomGraph.Options(4,50,50,true,"Microphone",true),List.of(source));
            check(patch.nodes().stream().anyMatch(n->n.kind().equals("WAV")&&n.file().equals(path.toString())));
            check(patch.nodes().stream().noneMatch(n->n.kind().equals("Microphone")));
            var grown=GraphGrowth.grow(List.of(source),10,4800,new Random(2));check(grown.nodes().size()==11);
            var fixed=GraphFixer.index(GraphFixer.fix(List.of(source,node("dense","Dense",null))).nodes());check(fixed.get("dense").input().equals("file")&&fixed.get("file").input()==null);
        }finally{GraphArchive.removeTree(dir);}
    }
    static void continuousMicrophoneAudio()throws Exception{
        SampleStream fifo=new SampleStream(4);fifo.append(new float[]{1,2,3});check(fifo.take(4)==null);check(Arrays.equals(fifo.take(2),new float[]{1,2}));fifo.append(new float[]{4,5,6,7});check(fifo.dropped()==1);var read=fifo.takeStamped(4);check(read.firstSample()==3&&Arrays.equals(read.samples(),new float[]{4,5,6,7}));
        check(Arrays.equals(AudioOutput.nativePcm(new float[]{-1,0,.25f,32767/32768f}),new byte[]{0,(byte)128,0,0,0,32,(byte)255,127}));
        try{AudioOutput.packet(new float[]{.5f},new int[]{1},null);throw new AssertionError("Untimed tensor accepted");}catch(IOException expected){}
        Path dir=Files.createTempDirectory("ganglion-live-mic");
        try(Engine engine=new Engine()){
            Path path=dir.resolve("live.wav");engine.interval=10;
            Engine.Node mic=node("m","Microphone",null),gain=node("g","Gain","m").config(50,"linear","",false),observe=node("o","Observe","g");
            engine.graph=List.of(mic,gain,observe);
            engine.audio.startRecording("o",path);
            engine.clock.submit(()->{
                Engine.Mic capture=new Engine.Mic("");capture.active=true;engine.microphones.put("",capture);
                float[] input=new float[960];for(int i=0;i<input.length;i++)input[i]=(i<480?.5f:-.5f);capture.samples.append(input);
                engine.running=true;engine.tick();check(engine.frame.errors().isEmpty());check(engine.frame.values().get("o").length==480);check(engine.frame.values().get("o")[0]==.25f);
                check(engine.publishedStamps.get("o").firstSample()==0);engine.tick();check(engine.frame.values().get("o")[0]==-.25f);
                check(engine.publishedStamps.get("o").firstSample()==480);check(capture.samples.available()==0);engine.pause();
            }).get();
            engine.audio.stopRecording();byte[] data=Files.readAllBytes(path);check(data.length==44+960*2);
            check(data[45]==32&&data[44+480*2+1]==(byte)224);
            var loaded=Ganglion.decodeGraph(Ganglion.graphProperties(List.of(mic.config(48000,"linear","",false)),100,null));check(loaded.nodes().get(0).units()==48000);
            Path source=dir.resolve("source.wav");try(AudioOutput.WavWriter writer=new AudioOutput.WavWriter(source)){writer.append(AudioOutput.nativePcm(new float[]{.25f,.5f,-.25f,-.5f}));}
            try(AudioFile audio=new AudioFile(source.toString(),"","")){check(Arrays.equals(audio.streamFrames(3),new float[]{.25f,.5f,-.25f}));check(Arrays.equals(audio.streamFrames(3),new float[]{-.5f,.25f,.5f}));}
            check(Arrays.equals(SampleStream.fit(new float[]{0,1},3),new float[]{0,.5f,1}));
        }finally{GraphArchive.removeTree(dir);}
    }
    static void microphoneDevices()throws Exception{
        check(Microphones.devices().get(0).id().isEmpty());
        check(Microphones.label("").equals("System default"));
        check(Microphones.effective("","preferred").equals("preferred"));check(Microphones.effective("explicit","preferred").equals("explicit"));check(Microphones.effective(Microphones.SYSTEM_OVERRIDE,"preferred").isEmpty());check(Microphones.effective("","").isEmpty());
        javax.sound.sampled.Mixer.Info info=new javax.sound.sampled.Mixer.Info("Test microphone","Vendor","Description","1"){};
        String id=Microphones.identity(info)+".1";
        var device=new Microphones.Device(id,"Test microphone",info);
        check(Microphones.label(id).equals("Test microphone"));check(Microphones.resolve(id,List.of(Microphones.DEFAULT,device)).equals(device));
        try{Microphones.resolve(id,List.of(Microphones.DEFAULT));throw new AssertionError("Missing device silently fell back");}catch(IOException expected){}
        var n=node("mic","Microphone",null).config(512,"linear",id,false);
        var restored=Ganglion.decodeGraph(Ganglion.graphProperties(List.of(n),100,null)).nodes().get(0);
        check(restored.file().equals(id));
        var inherited=n.config(512,"linear","",false);var explicitSystem=n.config(512,"linear",Microphones.SYSTEM_OVERRIDE,false);
        check(Ganglion.decodeGraph(Ganglion.graphProperties(List.of(inherited),100,null)).nodes().get(0).file().isEmpty());
        check(Ganglion.decodeGraph(Ganglion.graphProperties(List.of(explicitSystem),100,null)).nodes().get(0).file().equals(Microphones.SYSTEM_OVERRIDE));
        var resampler=new Microphones.Resampler(44100);ArrayList<Double> out=new ArrayList<>();for(int i=0;i<=44100;i++)resampler.accept(.25f,out::add);
        check(Math.abs(out.size()-48001)<=1);check(out.stream().allMatch(x->x==.25));
        try(Engine engine=new Engine()){engine.syncMicrophones(List.of(n));check(engine.microphones.isEmpty());}
    }
    static void webcamAudio()throws Exception{
        check(Webcam.backends(true).equals(List.of("DSHOW","MSMF","ANY"))&&Webcam.backends(false).equals(List.of("ANY")));
        var packet=new java.io.ByteArrayOutputStream();packet.write("OK\t2\t1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));packet.write(new byte[]{1,2,3,4,5,6});
        var cameraInput=new java.io.ByteArrayInputStream(packet.toByteArray());var dimensions=Webcam.readDimensions(cameraInput);check(dimensions.width()==2&&dimensions.height()==1);
        check(Arrays.equals(Webcam.readFrame(cameraInput,dimensions).rgb(),new byte[]{1,2,3,4,5,6}));
        try{Webcam.readFrame(cameraInput,dimensions);throw new AssertionError("Truncated camera frame accepted");}catch(java.io.EOFException expected){}
        try{Webcam.readDimensions(new java.io.ByteArrayInputStream("ERR\tDevice busy\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));throw new AssertionError("Error header accepted");}catch(IOException expected){check(expected.getMessage().equals("Device busy"));}
        byte[] pixels={0,10,(byte)255, (byte)255,20,0, 64,30,40, (byte)128,40,50};
        Webcam.Frame frame=new Webcam.Frame(2,2,pixels,System.nanoTime());
        var red=new Webcam.Config(0,"Red","Rows");
        check(Webcam.Config.parse(red.encode()).equals(red));
        float[] rows=Webcam.audio(frame,red,0,5);
        check(rows[0]==-1&&rows[1]==1&&rows[4]==-1);
        float[] cols=Webcam.audio(frame,new Webcam.Config(0,"Red","Columns"),0,4);
        check(cols[0]==rows[0]&&cols[1]==rows[2]&&cols[2]==rows[1]);
        float[] snake=Webcam.audio(frame,new Webcam.Config(0,"Red","Serpentine"),0,4);
        check(snake[2]==rows[3]&&snake[3]==rows[2]);
        float[] rgb=Webcam.audio(frame,new Webcam.Config(0,"RGB interleaved","Rows"),0,4);
        check(rgb[0]==-1&&rgb[2]==1&&rgb[3]==1);
        Engine.Node camera=node("cam","Webcam",null).config(4800,"linear",red.encode(),false),observe=node("out","Observe","cam");
        check(!Engine.canWire(List.of(camera,observe),"out","cam"));
        try(Engine engine=new Engine()){
            engine.cameraFrames.put(0,frame);engine.activeFrames=480;
            Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();
            float[] out=engine.evaluate(observe,Map.of("cam",camera,"out",observe),values,shapes,new HashMap<>(),new HashSet<>());
            check(out.length==480&&out[1]==1&&engine.audioStamps.get("out").frames()==480);
            engine.syncCameras(List.of(camera));check(engine.cameras.isEmpty());
        }
        check(Ganglion.decodeGraph(Ganglion.graphProperties(List.of(camera),100,null)).nodes().get(0).file().equals(red.encode()));
        try{new RandomGraph(new Random(9)::nextDouble).generate(new RandomGraph.Options(3,40,100,true,"Microphone"),List.of(camera));throw new AssertionError("Hidden Webcam generated");}catch(IllegalArgumentException expected){}
        check(List.of(Ganglion.KINDS).contains("Audio Fit"));check(Ganglion.displayKind("Audio Fit").equals("Sonify"));
        var legacy=node("legacy","Audio Fit",null);check(Ganglion.decodeGraph(Ganglion.graphProperties(List.of(legacy),100,null)).nodes().get(0).kind().equals("Audio Fit"));
        try(Engine engine=new Engine()){
            Engine.Node input=node("input","File",null),sonify=node("fit","Audio Fit","input");
            engine.activeFrames=4800;
            Map<String,float[]> values=new HashMap<>();values.put("input",new float[]{-1,1});
            Map<String,int[]> shapes=new HashMap<>();shapes.put("input",new int[]{2});
            float[] audio=engine.evaluate(sonify,Map.of("input",input,"fit",sonify),values,shapes,new HashMap<>(),new HashSet<>());
            check(audio.length==4800&&audio[0]==-1&&audio[4799]==1);
            check(engine.audioStamps.get("fit").frames()==4800);
        }
    }
    static void signalAura(){
        var silent=SignalAura.measure(new float[4800]);check(silent.rms()==0);
        var full=SignalAura.measure(new float[]{-1,1,-1,1});check(full.rms()==1);
        var small=SignalAura.measure(new float[]{.25f,-.25f});check(small.rms()==.25);
        check(SignalAura.activityColor(0).equals(SignalAura.LOW));
        check(SignalAura.activityColor(1).equals(SignalAura.HIGH));
        check(SignalAura.activityColor(SignalAura.strength(full.rms())).getBlue()>SignalAura.activityColor(0).getBlue());
        float[] wave=new float[4800];for(int i=0;i<wave.length;i++)wave[i]=(float)Math.sin(i*.07)*.7f;
        float[] copy=wave.clone();var profile=SignalAura.measure(wave);check(profile.rms()>.4&&profile.rms()<.6);check(Arrays.equals(wave,copy));
        check(profile.peaks().length==SignalAura.POINTS&&profile.envelope().length==SignalAura.POINTS);
        var state=new SignalAura.State();long now=1_000_000_000L;
        state.update(wave,true,now);check(state.level>0&&state.pulses.size()==1);
        state.update(wave,true,now+120_000_000L);check(state.pulses.size()==1);
        state.update(wave.clone(),true,now+220_000_000L);check(state.pulses.size()==2);
        var image=new java.awt.image.BufferedImage(500,400,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var graphics=image.createGraphics();SignalAura.paint(graphics,state,170,150,154,100,1,now+300_000_000L);graphics.dispose();
        check((image.getRGB(250,120)>>>24)>0);
        double before=state.level;state.update(wave,false,now+1_300_000_000L);check(state.pulses.isEmpty()&&state.level<before);
        var empty=new SignalAura.State();empty.update(new float[1],true,now);check(empty.level==0&&empty.pulses.isEmpty());
        var invalid=SignalAura.measure(new float[]{Float.NaN,Float.POSITIVE_INFINITY,0});check(invalid.rms()==0);
        var field=new SignalAura();field.state("a");field.state("b");field.retain(Set.of("a"));check(field.states.size()==1);
        var low=new SignalAura.State();low.profile=SignalAura.measure(new float[]{0});low.available=true;low.level=0;
        var high=new SignalAura.State();high.profile=SignalAura.measure(new float[]{1});high.available=true;high.level=1;
        var map=new SignalAura.Heatmap();
        var heat=map.render(List.of(new SignalAura.Emitter(low,50,100,76),new SignalAura.Emitter(high,145,100,76)),220,200,now);
        int red=heat.getRGB(10,20),white=heat.getRGB(29,20),between=heat.getRGB(19,20);
        check((red>>>24)>70&&(white>>>24)>180&&(between>>>24)>40);
        check((white&255)>(red&255));check(heat.getRGB(43,0)==0);
        // Quiet numerical graphs must use the full color range instead of collapsing to red.
        var auto=new SignalAura();long later=now+2_000_000_000L;
        float[] tiny={.00001f},medium={.001f},strong={.01f};
        auto.state("tiny").observe(tiny,true,now,3_000_000_000L);
        auto.state("middle").observe(medium,true,now,3_000_000_000L);
        auto.state("strong").observe(strong,true,now,3_000_000_000L);
        double ref=auto.calibrate(now,0);
        check(ref<.002&&SignalAura.exposure(.01,ref)==1);
        check(SignalAura.exposure(.00001,ref)<.2);
        check(SignalAura.exposure(.001,.01)>.4&&SignalAura.exposure(.001,.01)<.5);
        auto.state("strong").colorize(ref,now);
        auto.state("strong").observe(strong,true,later,3_000_000_000L);
        auto.state("strong").colorize(ref,later);
        check(auto.state("strong").level>.95); // slow ticks retain measured energy
        auto.state("strong").observe(null,true,later+100_000_000L,3_000_000_000L);
        check(auto.state("strong").available);
        auto.state("strong").observe(null,true,later+4_000_000_000L,3_000_000_000L);
        check(!auto.state("strong").available);
        auto.state("strong").observe(strong,false,later+5_000_000_000L,3_000_000_000L);
        check(!auto.state("strong").available);
        try(Engine engine=new Engine()){
            engine.activeFrames=480;
            Engine.Node gain=node("gain","Gain",null).config(50,"linear","",false);
            try{engine.invokeRaw("gain",new float[]{1,-1},new int[]{2},Map.of("gain",gain),new HashSet<>());}catch(IOException ex){throw new AssertionError(ex);}
            check(Arrays.equals(engine.callableOutputs.get("gain"),new float[]{.5f,-.5f}));
            engine.captureCallableActivity=false;engine.callableOutputs.clear();
            try{engine.invokeRaw("gain",new float[]{1},new int[]{1},Map.of("gain",gain),new HashSet<>());}catch(IOException ex){throw new AssertionError(ex);}
            check(engine.callableOutputs.isEmpty());
        }
    }
    static void adaptiveLearning(){
        Engine.Node n=node("adaptive","Dense",null);
        var policy=new AdaptiveLearning();float[] quiet={.1f,-.1f};int[] dims={2};
        int trials=0;
        for(int tick=0;tick<1000;tick+=5){
            if(policy.due(n,tick,quiet,dims)){policy.completed(tick,5,false);trials++;}
        }
        check(policy.multiplier==16&&trials<40&&policy.skipped>160);
        check(policy.due(n,1000,new float[]{1,-1},dims)); // material stimulus change wakes immediately
        check(policy.multiplier==1);policy.completed(1000,5,true);
        check(policy.due(n,1005,quiet,dims));policy.completed(1005,5,false);
        for(int tick=1010;tick<1150;tick+=5)if(policy.due(n,tick,quiet,dims))policy.completed(tick,5,false);
        check(policy.multiplier>1);
        Engine.Node edited=n.learn(n.learning().config(true,.02,5));
        check(policy.due(edited,1150,quiet,dims)&&policy.multiplier==1);
        policy.completed(1150,5,true);
        check(policy.due(edited.move(200,300),1155,quiet,dims)); // dragging is not a configuration change
        try(Engine engine=new Engine()){
            long tick=Math.floorMod(n.id().hashCode(),n.learning().every());
            int ran=0;
            for(int j=0;j<200;j++){
                engine.ticks=tick+j*5;
                if(engine.shouldLearn(n,quiet,dims)){engine.learningPolicies.get(n.id()).completed(engine.ticks,5,false);ran++;}
            }
            check(ran<40&&engine.totalSkippedLearning>160);
            engine.adaptiveLearning=false;check(engine.shouldLearn(n,quiet,dims)&&!engine.learningPolicies.containsKey(n.id()));
        }
    }
    static void localLinear()throws Exception{
        Engine.Node dense=node("d","Dense",null).config(2,"linear","",false);
        var spec=LinearLayer.spec(dense,new float[]{1,2,3},new int[]{3});
        LinearLayer layer=new LinearLayer(spec,new float[]{1,2,3,4,5,6,7,8});
        check(Arrays.equals(layer.evaluate(new float[]{1,2,3},spec).values(),new float[]{29,36}));
        float[] before=layer.weights.clone();
        check(Arrays.equals(layer.trial(new float[]{1,2,3},spec,0,new float[]{1}).values(),new float[]{30,36}));
        check(Arrays.equals(layer.weights,before));
        layer.apply(0,new float[]{1});check(layer.weights[0]==2);
        var conv=node("c","Conv1D",null).config(1,"linear","",false);
        float[] input={1,2,3};var convSpec=LinearLayer.spec(conv,input,new int[]{3});
        var convolution=new LinearLayer(convSpec,new float[]{1,2,3,4});
        check(Arrays.equals(convolution.evaluate(input,convSpec).values(),new float[]{12,18,12}));
        var matrix=LinearLayer.spec(dense,new float[]{1,2,3,4},new int[]{2,2});
        var d2=new LinearLayer(matrix,new float[]{1,2,3,4,5,6});
        check(Arrays.equals(d2.evaluate(new float[]{1,2,3,4},matrix).values(),new float[]{12,16,20,28}));
        Path raw=Files.createTempFile("ganglion-local-layer",".raw");
        try{layer.write(raw);check(Arrays.equals(LinearLayer.read(raw,spec).weights,layer.weights));}finally{Files.deleteIfExists(raw);}
        try(Engine engine=new Engine()){
            engine.activeFrames=480;Engine.Node source=node("source","Sine",null);
            Engine.Node target=dense.wire("source");
            Map<String,Engine.Node> graph=Map.of(source.id(),source,target.id(),target);
            Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();Map<String,String> errors=new HashMap<>();
            float[] output=engine.evaluate(target,graph,values,shapes,errors,new HashSet<>());
            check(output!=null&&output.length==2&&errors.isEmpty()&&engine.worker==null&&engine.localLayers.containsKey(target.id()));
            engine.ticks=Math.floorMod(target.id().hashCode(),target.learning().every());
            values.clear();shapes.clear();errors.clear();
            output=engine.evaluate(target,graph,values,shapes,errors,new HashSet<>());
            check(output!=null&&errors.isEmpty()&&engine.worker==null&&engine.learningStats.containsKey(target.id()));
        }
    }
    static void fastTransport()throws Exception{
        float[] values={1,-.5f,0,3};byte[] raw=Engine.bytes(values);
        java.io.ByteArrayOutputStream response=new java.io.ByteArrayOutputStream();
        response.write("OKB\t2,2\t16\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));response.write(raw);
        response.write("OK\tNEXT\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var in=new java.io.ByteArrayInputStream(response.toByteArray());var tensor=Engine.Worker.readBinary(in);
        check(Arrays.equals(tensor.values(),values)&&Arrays.equals(tensor.shape(),new int[]{2,2}));
        check(Engine.Worker.readLine(in).equals("OK\tNEXT"));
        try{Engine.Worker.readBinary(new java.io.ByteArrayInputStream("ERR\tbad input\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));throw new AssertionError("Expected worker error");}catch(IOException expected){check(expected.getMessage().equals("bad input"));}
        Engine.Node a=node("a","Dense",null),b=node("b","Dense",null);int ac=0,bc=0,overlap=0;
        for(int tick=0;tick<20;tick++){boolean aa=Engine.learningDue(a,tick),bb=Engine.learningDue(b,tick);if(aa)ac++;if(bb)bc++;if(aa&&bb)overlap++;}
        check(ac==4&&bc==4&&overlap==0);
    }
    static void flatPrune(){
        var mic=node("mic","Microphone",null);
        var k=node("k","Keflex",null);
        var loud=node("loud","Dense","mic");
        var zero=node("zero","Dense","mic");
        var quiet=node("quiet","Dense","mic");
        var almost=node("almost","Dense","mic");
        var staticChannels=node("channels","Conv1D","mic");
        var movingChannels=node("moving","Conv1D","mic");
        var missing=node("missing","Dense","mic");
        List<Engine.Node> graph=List.of(mic,k,loud,zero,quiet,almost,staticChannels,movingChannels,missing);
        Map<String,float[]> values=Map.of("loud",new float[]{2,2,2},"zero",new float[]{0,0},
            "quiet",new float[]{-.00000001f,.00000001f},"almost",new float[]{1,1.00001f},
            "channels",new float[]{-1,1,-1,1},"moving",new float[]{-1,1,1,1},"mic",new float[]{0,0});
        Map<String,int[]> shapes=Map.of("channels",new int[]{2,2},"moving",new int[]{2,2});
        var frame=new Engine.Frame(values,shapes,Map.of(),10,1);
        check(GraphPrune.flatFirst(graph,3,false,frame,new Random(1)).removed().equals(Set.of("loud","zero","channels")));
        check(GraphPrune.flatFirst(graph,4,false,frame,new Random(5)).removed().equals(Set.of("loud","zero","channels","almost")));
        check(GraphPrune.variation(values.get("quiet"),null)==2);
        check(GraphPrune.variation(values.get("channels"),shapes.get("channels"))==0);
        check(GraphPrune.variation(values.get("moving"),shapes.get("moving"))==2);
        check(Double.isInfinite(GraphPrune.variation(null,null)));
        check(!GraphPrune.flatFirst(graph,6,false,frame,new Random(1)).removed().contains("missing"));
        check(GraphPrune.flatFirst(graph,3,false,null,new Random(4)).removed().equals(GraphPrune.random(graph,3,false,new Random(4)).removed()));
        var errored=new Engine.Frame(values,shapes,Map.of("loud","bad output"),10,2);
        check(!GraphPrune.flatFirst(graph,2,false,errored,new Random(6)).removed().contains("loud"));
    }
    static void radialGrowth(){
        var root=node("root","Microphone",null).move(0,0);
        ArrayList<Engine.Node> occupied=new ArrayList<>();occupied.add(root);
        Random random=new Random(17);
        // Even when one parent is repeatedly used and its inner rings fill,
        // every quadrant gets space rather than falling back to a rightward line.
        for(int i=0;i<80;i++){
            var next=GraphGrowth.place(node("n"+i,"Dense","root"),root,occupied,random);
            check(GraphGrowth.free(next.x(),next.y(),occupied));occupied.add(next);
        }
        check(occupied.stream().filter(n->n.x()<-100).count()>10);
        check(occupied.stream().filter(n->n.x()>100).count()>10);
        check(occupied.stream().filter(n->n.y()<-100).count()>10);
        check(occupied.stream().filter(n->n.y()>100).count()>10);
        check(occupied.get(0).equals(root));
        var grown=GraphGrowth.grow(List.of(root),100,4800,new Random(17));
        check(grown.nodes().get(0).equals(root));
        check(grown.added().stream().anyMatch(n->n.x()<-100));
        check(grown.added().stream().anyMatch(n->n.x()>100));
        check(grown.added().stream().anyMatch(n->n.y()<-100));
        check(grown.added().stream().anyMatch(n->n.y()>100));
    }
    static void graphPrune()throws Exception{
        var mic=node("mic","Microphone",null).move(11,22);
        var k=node("k","Keflex",null).move(33,44);
        var a=node("a","Dense","mic").move(100,200);
        var b=node("b","Conv1D","a") .move(300,400);
        b=b.learn(b.learning().reward("k").mutation(Engine.signal("a")));
        var mixer=node("m","Mixer","a").extras(List.of("b","mic")).move(500,200);
        var out=node("o","Observe","m").move(700,200);
        List<Engine.Node> original=List.of(mic,k,a,b,mixer,out);
        var exact=GraphPrune.remove(original,Set.of("a"));
        var m=GraphFixer.index(exact.nodes());
        check(exact.nodes().size()==5&&exact.removed().equals(Set.of("a")));
        check(m.get("b").input()==null&&m.get("b").learning().mutation()==null);
        check(m.get("b").learning().reward().equals("k")&&m.get("b").learning().enabled());
        check(m.get("m").input().equals("b")&&m.get("m").extraInputs().equals(List.of("mic")));
        check(m.get("b").x()==300&&m.get("b").y()==400&&m.get("o").equals(out));
        var random=GraphPrune.random(original,2,false,new Random(5));
        check(random.removed().equals(Set.of("a","b"))&&random.nodes().size()==4);
        check(GraphFixer.index(random.nodes()).get("m").input().equals("mic"));
        check(random.nodes().contains(mic)&&random.nodes().contains(k));
        check(GraphPrune.random(original,6,true,new Random(1)).nodes().isEmpty());
        try{GraphPrune.random(original,3,false,new Random(2));throw new AssertionError("Expected insufficient eligible nodes");}catch(IllegalArgumentException expected){}
        var grown=GraphGrowth.grow(List.of(mic,k),40,4800,new Random(7));
        var p=GraphPrune.random(grown.nodes(),12,false,new Random(9));
        check(p.removed().size()==12&&p.nodes().size()==30);
        check(GraphPrune.random(grown.nodes(),12,false,new Random(9)).removed().equals(p.removed()));
        for(var n:p.nodes()){
            for(var port:GraphFixer.Port.values()){String ref=Engine.refNode(GraphFixer.get(n,port));check(ref==null||!p.removed().contains(ref));}
            for(String id:n.extraInputs())check(!p.removed().contains(id));
        }
        check(Ganglion.decodeGraph(Ganglion.graphProperties(p.nodes(),100,null)).nodes().size()==30);
    }
    static void graphGrowth()throws Exception{
        var mic=node("mic","Microphone",null).move(0,0);
        var k1=node("k1","Keflex",null).move(0,200);
        var k2=node("k2","Keflex",null).move(0,400);
        var k3=node("k3","Keflex",null).move(0,600);
        List<Engine.Node> original=List.of(mic,k1,k2,k3);
        var grown=GraphGrowth.grow(original,40,4800,new Random(7));
        check(grown.nodes().size()==44&&grown.added().size()==40&&grown.nodes().subList(0,4).equals(original));
        check(grown.added().stream().anyMatch(n->n.kind().equals("Dense"))&&grown.added().stream().anyMatch(n->n.kind().equals("Conv1D")));
        Set<String> known=new HashSet<>(original.stream().map(Engine.Node::id).toList());
        for(var n:grown.added()){
            check(known.contains(n.input()));
            if(n.kind().equals("Delay")){check(DelayMemory.requested(n,100)>=1&&DelayMemory.requested(n,100)<=10000);known.add(n.id());continue;}
            if(n.kind().equals("Repeat")){check(RepeatMemory.Config.parse(n.file()).samples()>0);known.add(n.id());continue;}
            check(Engine.trainable(n.kind())&&n.learning().enabled());
            Set<String> local=new HashSet<>();local.add(n.input());
            for(String ref:List.of(n.learning().reward(),n.learning().mutation())){check(known.contains(Engine.refNode(ref)));local.add(Engine.refNode(ref));}
            check(local.size()==3);known.add(n.id());
        }
        var continued=GraphGrowth.grow(grown.nodes(),10,4800,new Random(9));
        check(continued.nodes().subList(0,44).equals(grown.nodes())&&continued.added().size()==10);
        check(Ganglion.decodeGraph(Ganglion.graphProperties(continued.nodes(),100,null)).nodes().size()==54);
        var scarce=GraphGrowth.grow(List.of(mic),5,4800,new Random(3));check(scarce.added().stream().allMatch(n->n.input()!=null&&(Set.of("Delay","Repeat").contains(n.kind())||n.learning().reward()!=null)));
        try{GraphGrowth.grow(List.of(),1,4800,new Random());throw new AssertionError("Missing source");}catch(IllegalArgumentException expected){}
        var longBlock=GraphGrowth.grow(List.of(mic),20,240000,new Random(6));check(longBlock.nodes().size()==21);
        check(Ganglion.PALETTE_KINDS.equals(List.of("Body Sensors","Muscle Output","Concatenate","Microphone","Webcam","WAV","Keflex","Conv1D","Conv2D","Dense","Observe","Mixer","Gain","Delay","Repeat")));
        byte[] audio=AudioOutput.sonified(new float[]{-1,1},new int[]{2},480);check(audio.length==960&&audio[0]==0&&audio[1]==(byte)128&&audio[958]==(byte)255&&audio[959]==127);
    }
    static void repeatNodes()throws Exception{
        check(RepeatMemory.BUDGET==5L*1024*1024*1024);
        var cfg=new RepeatMemory.Config(1,2);
        var state=new RepeatMemory.State(cfg,"s");
        float[] first=new float[48];for(int i=0;i<48;i++)first[i]=i+1;
        check(Arrays.equals(state.process(first,48),new float[48]));
        check(Arrays.equals(state.process(null,48),first));
        check(Arrays.equals(state.process(null,48),first));
        check(state.recording());
        float[] second=new float[72];Arrays.fill(second,2);
        float[] partial=state.process(second,72);
        for(int i=0;i<72;i++)check(partial[i]==(i<48?0:2));
        var node=RepeatMemory.configure(node("r","Repeat","s"),cfg);
        var source=node("s","Sine",null);
        try(Engine engine=new Engine()){
            engine.activeFrames=48;
            Map<String,Engine.Node> index=GraphFixer.index(List.of(source,node));
            Map<String,float[]> values=new HashMap<>();Map<String,int[]> shapes=new HashMap<>();Map<String,String> errors=new HashMap<>();
            values.put("s",new float[]{.2f,.6f});shapes.put("s",new int[]{2});
            check(Arrays.equals(engine.evaluate(node,index,values,shapes,errors,new HashSet<>()),new float[48]));
            values.clear();shapes.clear();float[] playback=engine.evaluate(node,index,values,shapes,errors,new HashSet<>());
            check(playback.length==48&&Math.abs(playback[0]-.2f)<1e-6&&Math.abs(playback[47]-.6f)<1e-6&&engine.audioStamps.containsKey("r"));
        }
        var loaded=Ganglion.decodeGraph(Ganglion.graphProperties(List.of(source,node),100,null));
        check(RepeatMemory.Config.parse(loaded.nodes().get(1).file()).equals(cfg));
        var dense=node("d","Dense","s");var mix=node("m","Mixer","d");
        var repair=GraphFixer.fixWithRepeat(List.of(source,dense,mix),false,Set.of(),new Random(0){public int nextInt(int bound){return 0;}});
        var added=repair.nodes().stream().filter(n->n.kind().equals("Repeat")).findFirst().orElseThrow();
        check(added.input().equals("d")&&GraphFixer.index(repair.nodes()).get("m").extraInputs().contains(added.id()));
        check(GraphFixer.fixWithRepeat(repair.nodes(),false,Set.of(),new Random(0)).nodes().size()==4);
        check(GraphGrowth.grow(List.of(source),100,4800,new Random(4)).added().stream().anyMatch(n->n.kind().equals("Repeat")));
        var patch=new RandomGraph(()->Math.nextDown(1.0)).generate(new RandomGraph.Options(12,50,50,true,"Microphone",true));
        check(patch.nodes().stream().anyMatch(n->n.kind().equals("Repeat")));
    }
    static void delayHistories()throws Exception{
        var a=node("a","Delay","s").config(32,"linear",DelayMemory.setting(300),false);
        var b=node("b","Delay","a").config(32,"linear",DelayMemory.setting(200),false);
        var c=node("c","Delay","s").config(32,"linear",DelayMemory.setting(1000),false);
        var source=node("s","Sine",null);
        List<Engine.Node> nodes=List.of(source,a,b,c);
        check(Engine.canWire(nodes,"a","b"));
        var memory=new DelayMemory();
        for(int tick=0;tick<=15;tick++){
            memory.prepare(nodes,100,tick);
            var av=memory.read(a,tick);var bv=memory.read(b,tick);var cv=memory.read(c,tick);
            check(av==null?tick<3:av.values()[0]==tick-3);
            if(tick>=5)check(bv!=null&&bv.values()[0]==tick-5);
            if(tick>=10)check(cv!=null&&cv.values()[0]==tick-10);
            memory.commit(tick,Map.of("s",new float[]{tick},"a",av==null?new float[]{0}:av.values()),Map.of("s",new int[]{1},"a",new int[]{1}),Map.of());
        }
        check(memory.histories.size()==2);
        memory.prepare(nodes,200,16);check(memory.read(a,16)==null);
        var limited=new DelayMemory(100);
        for(int tick=0;tick<=5;tick++){limited.prepare(List.of(source,a),100,tick);limited.commit(tick,Map.of("s",new float[100]),Map.of("s",new int[]{100}),Map.of());check(limited.retainedBytes()<=100);}
        check(limited.missing(a,6));
        var saved=Ganglion.decodeGraph(Ganglion.graphProperties(nodes,100,null));
        check(saved.nodes().stream().filter(n->n.kind().equals("Delay")).map(n->DelayMemory.requested(n,100)).collect(java.util.stream.Collectors.toSet()).equals(Set.of(200,300,1000)));
        var grown=GraphGrowth.grow(List.of(source),100,4800,new Random(8));
        var index=GraphFixer.index(grown.nodes());
        check(grown.added().stream().anyMatch(n->n.kind().equals("Delay")&&index.get(n.input()).kind().equals("Delay")));
        check(grown.added().stream().filter(n->n.kind().equals("Delay")).map(n->n.file()).distinct().count()>1);
        check(DelayMemory.blocks(c.config(32,"linear",DelayMemory.setting(10000),false),300)*300<=10000);
    }
    static void recurrentGraphs()throws Exception{
        var source=node("s","Sine",null).move(0,0);
        var delay=node("delay","Delay",null).move(0,250);
        var mixer=node("mix","Mixer","s").move(250,0);
        var gain=node("g","Gain","mix").config(100,"linear","",false).move(500,0);
        var repair=GraphFixer.fix(List.of(source,delay,mixer,gain));
        var map=GraphFixer.index(repair.nodes());
        check(map.get("mix").extraInputs().contains("delay"));
        check(Engine.dependsOn(map.get("delay").input(),"mix",map,new HashSet<>()));
        check(GraphFixer.fix(repair.nodes()).added()==0);
        check(Ganglion.decodeGraph(Ganglion.graphProperties(repair.nodes(),100,null)).nodes().size()==4);
        var patch=new RandomGraph(new Random(5)::nextDouble).generate(new RandomGraph.Options(4,50,100,true,"Microphone",true));
        check(patch.nodes().size()==9);
        var d=patch.nodes().stream().filter(n->n.kind().equals("Delay")).findFirst().orElseThrow();
        var idx=GraphFixer.index(patch.nodes());
        var m=patch.nodes().stream().filter(n->n.extraInputs().contains(d.id())).findFirst().orElseThrow();
        check(Engine.dependsOn(d.input(),m.id(),idx,new HashSet<>()));
        check(GraphFixer.fix(patch.nodes()).nodes().stream().anyMatch(n->n.kind().equals("Delay")&&n.input()!=null));
        check(Ganglion.decodeGraph(Ganglion.graphProperties(patch.nodes(),100,null)).nodes().size()==9);
        try(Engine engine=new Engine()){
            var fixedDelay=delay.wire("mix");
            var fixedMixer=mixer.extras(List.of("delay"));
            engine.graph=List.of(source,fixedDelay,fixedMixer);
            engine.interval=10;engine.running=true;
            long deadline=System.nanoTime()+3_000_000_000L;
            while(engine.frame.ticks()<3&&System.nanoTime()<deadline)Thread.sleep(5);
            engine.pause();
            var frame=engine.frame;
            check(frame.ticks()>=3&&frame.errors().isEmpty()&&frame.warnings().isEmpty());
            check(frame.values().get("delay").length==480&&frame.values().get("mix").length==480);
            check(Engine.rms(frame.values().get("delay"))>0);
        }
    }
    static void microphoneMixerWiring(){
        var mic=node("mic","Microphone",null).move(0,0);
        var extra=node("extra","Microphone",null).move(0,200);
        var dense=node("dense","Dense","mic").move(200,0);
        var mixer=node("mix","Mixer",null).move(450,0);
        var empty=GraphFixer.index(GraphFixer.fix(List.of(mic,extra,mixer)).nodes()).get("mix");
        check(empty.input()==null&&empty.extraInputs().isEmpty());
        var fixed=GraphFixer.index(GraphFixer.fix(List.of(mic,extra,dense,mixer)).nodes()).get("mix");
        check(fixed.input().equals("dense")&&fixed.extraInputs().isEmpty());
        var manual=mixer.wire("mic").extras(List.of("extra"));
        check(Engine.canWire(List.of(mic,extra,manual),"mic","mix"));
        check(GraphFixer.index(GraphFixer.fix(List.of(mic,extra,manual)).nodes()).get("mix").equals(manual));
        for(boolean recurrent:new boolean[]{false,true})for(int count:new int[]{1,3,12})for(int seed=0;seed<12;seed++){
            var patch=new RandomGraph(new Random(seed)::nextDouble).generate(new RandomGraph.Options(count,50,100,true,"Microphone",recurrent),List.of(mic,extra));
            var index=GraphFixer.index(patch.nodes());
            for(var n:patch.nodes())if(n.kind().equals("Mixer")){
                check(!index.get(n.input()).kind().equals("Microphone"));
                check(n.extraInputs().stream().noneMatch(id->index.get(id).kind().equals("Microphone")));
            }
        }
    }
    static void graphRepair(){
        Engine.Node source=node("s","Sine",null).move(0,0),dense=node("d","Dense",null).move(230,10),out=node("o","Observe",null).move(690,10),fit=node("f","Audio Fit",null).move(460,10);
        var result=GraphFixer.fix(List.of(source,dense,out,fit));
        var m=GraphFixer.index(result.nodes());check(result.nodes().size()==4&&result.issues().isEmpty());
        check(m.get("d").input().equals("s"));check(m.get("f").input().equals("d"));check(m.get("o").input().equals("f"));
        check(m.get("d").learning().reward().equals("signal:s")&&m.get("d").learning().mutation().equals("signal:s"));
        check(m.get("d").x()==230&&m.get("d").y()==10);
        check(GraphFixer.fix(result.nodes()).added()==0);
        var orphan=GraphFixer.fix(List.of(dense,out));check(orphan.added()==0&&orphan.issues().size()>=3);
        var fan=GraphFixer.fix(List.of(source,dense.wire("s"),node("d2","Dense",null).move(230,300),node("kf","Keflex",null).move(0,300)));
        check(fan.nodes().size()==4&&fan.nodes().stream().filter(n->n.kind().equals("Keflex")).count()==1);
        check(GraphFixer.index(fan.nodes()).get("d").input().equals("s"));
        check(GraphFixer.index(fan.nodes()).get("d2").learning().enabled());
        var noSource=GraphFixer.fix(List.of(node("a","Dense",null),node("b","Dense",null)));check(noSource.added()==0);
        var mixer=GraphFixer.fix(List.of(source,node("s2","Sine",null).move(0,200),node("m","Mixer",null).move(230,0)));
        check(mixer.issues().isEmpty()&&GraphFixer.index(mixer.nodes()).get("m").extraInputs().size()==1);
        var tensorMix=GraphFixer.fix(List.of(node("r","RMS","s"),source,node("m","Mixer","r")));check(tensorMix.issues().stream().noneMatch(i->i.node().equals("m")));
        var disabled=GraphFixer.fix(List.of(source,dense.learn(dense.learning().config(false,.01,5))));check(!GraphFixer.index(disabled.nodes()).get("d").learning().enabled());
        var broken=GraphFixer.fix(List.of(source,dense.wire("missing")));check(broken.removed()==1&&GraphFixer.index(broken.nodes()).get("d").input().equals("s"));
        // Even a much closer supplier must not monopolize the four ports.
        var k1=node("k1","Keflex",null).move(40,20);
        var k2=node("k2","Keflex",null).move(-100,100);
        var k3=node("k3","Keflex",null).move(-350,240);
        var diverse=GraphFixer.fix(List.of(source,dense.wire("s"),k1,k2,k3));
        Engine.Node d=GraphFixer.index(diverse.nodes()).get("d");
        Set<String> suppliers=new HashSet<>();
        for(GraphFixer.Port p:GraphFixer.Port.values())suppliers.add(Engine.refNode(GraphFixer.get(d,p)));
        check(suppliers.size()==3&&diverse.issues().isEmpty());
        var repeated=dense.wire("s").learn(dense.learning().reward("k1").mutation("k1"));
        var existing=List.of(source,repeated,k1,k2,k3);
        check(GraphFixer.index(GraphFixer.fix(existing).nodes()).get("d").equals(repeated));
        var rebalanced=GraphFixer.fix(existing,true);
        Engine.Node repaired=GraphFixer.index(rebalanced.nodes()).get("d");
        check(repaired.input().equals("s"));
        check(!Objects.equals(repaired.learning().reward(),repaired.learning().mutation()));
        check(rebalanced.nodes().size()==existing.size()&&rebalanced.added()==1&&rebalanced.removed()==1);
        check(GraphFixer.fix(rebalanced.nodes(),true).added()==0);
        var scarce=GraphFixer.fix(List.of(source,dense.wire("s"),k1));
        Engine.Node sd=GraphFixer.index(scarce.nodes()).get("d");
        check(sd.learning().reward()!=null&&sd.learning().mutation()!=null&&scarce.issues().isEmpty());
    }
    static void randomGraphs()throws Exception{
        for(int seed=0;seed<80;seed++){
            Random random=new Random(seed);
            var options=new RandomGraph.Options(12,50,50,true,"Microphone");
            RandomGraph.Patch patch=new RandomGraph(random::nextDouble).generate(options);
            check(patch.nodes().stream().filter(n->n.kind().equals("Microphone")).count()==1);
            check(patch.nodes().size()==15);
            check(patch.nodes().stream().allMatch(n->Ganglion.PALETTE_KINDS.contains(n.kind())&&!n.kind().equals("Keflex")));
            check(patch.nodes().stream().filter(n->Engine.trainable(n.kind())).allMatch(n->n.learning().enabled()));
            check(patch.nodes().stream().anyMatch(n->n.id().equals(patch.output())&&n.kind().equals("Observe")));
            Set<String> parents=new HashSet<>(),ids=new HashSet<>(),positions=new HashSet<>();
            for(Engine.Node n:patch.nodes()){
                check(ids.add(n.id()));check(positions.add(n.x()+":"+n.y()));
                if(n.input()!=null){check(Engine.canWire(patch.nodes(),n.input(),n.id()));parents.add(n.input());}parents.addAll(n.extraInputs());for(String ref:new String[]{n.learning().reward(),n.learning().mutation()})if(ref!=null)parents.add(Engine.refNode(ref));
            }
            check(patch.nodes().stream().filter(n->n.input()!=null&&!n.kind().equals("Observe")).allMatch(n->parents.contains(n.id())));
            check(patch.nodes().size()<=100);
            check(patch.nodes().stream().noneMatch(n->Set.of("Activation","Keflex").contains(n.kind())));
        }
        for(double value:new double[]{0,Math.nextDown(1.0)}){
            RandomGraph.Patch patch=new RandomGraph(()->value).generate(new RandomGraph.Options(24,100,100,true,"Microphone"));
            check(patch.nodes().size()==27);check(patch.output()!=null);
            check(patch.nodes().stream().noneMatch(n->Set.of("Gain","Concatenate","Activation").contains(n.kind())));
            check(patch.nodes().stream().filter(n->Engine.trainable(n.kind())).allMatch(n->n.learning().enabled()&&n.learning().reward()!=null&&n.learning().mutation()!=null));
        }
        RandomGraph.Options options=new RandomGraph.Options(8,60,60,true,"Microphone");
        var a=new RandomGraph(new Random(42)::nextDouble).generate(options);
        var b=new RandomGraph(new Random(42)::nextDouble).generate(options);
        try{new RandomGraph(new Random(1)::nextDouble).generate(options,List.of(node("k","Keflex",null)));throw new AssertionError("Keflex input accepted");}catch(IllegalArgumentException expected){}
        check(Ganglion.RANDOM_INPUT_KINDS.equals(Set.of("Microphone","WAV")));
        var single=new RandomGraph(new Random(8)::nextDouble).generate(new RandomGraph.Options(1,0,100,true,"Microphone"));
        check(single.nodes().size()==4&&single.nodes().stream().filter(n->n.kind().equals("Mixer")).count()==1);
        var index=GraphFixer.index(single.nodes());check(index.get(index.get(single.output()).input()).kind().equals("Mixer"));
        check(Ganglion.decodeGraph(Ganglion.graphProperties(single.nodes(),100,null)).nodes().size()==4);
        check(signature(a).equals(signature(b)));
    }
    static List<String> signature(RandomGraph.Patch p){
        List<String> ids=p.nodes().stream().map(Engine.Node::id).toList();
        return p.nodes().stream().map(n->n.kind()+":"+n.units()+":"+n.activation()+":"+n.x()+":"+n.y()+":"+ids.indexOf(n.input())+":"+ids.indexOf(n.learning().reward())+":"+ids.indexOf(n.learning().mutation())+":"+n.learning().enabled()+":"+n.learning().rate()+":"+n.learning().every()).toList();
    }
    static void surfaceTest()throws Exception{var grid=SignalSurface.pack(List.of(new float[]{-1,1},new float[]{1,-1}));check(grid.values()[0]==-1&&grid.values()[511]==1&&grid.values()[512]==1&&grid.values()[1023]==-1);var n=node("surface","Conv2D",null).config(1,"linear","",false);var spec=LinearLayer.spec(n,grid.values(),grid.shape());float[] w=new float[10];w[4]=1;check(Arrays.equals(new LinearLayer(spec,w).evaluate(grid.values(),spec).values(),grid.values()));check(SignalSurface.bilinear(new float[]{0,1,2,3},new int[]{2,2,1},.5,.5,0)==1.5f);}
    static void rewireTest(){List<Engine.Node> patch=new ArrayList<>();patch.add(node("source","Sine",null));patch.add(node("k","Keflex",null));for(int i=0;i<12;i++)patch.add(node("n"+i,i%3==0?"Conv2D":"Dense",null));patch.add(node("mix","Mixer",null));var first=GraphRewire.rewire(patch,new Random(1));var second=GraphRewire.rewire(first.nodes(),new Random(2));check(first.nodes().size()==patch.size()&&second.changed()>5);check(second.nodes().stream().filter(n->Engine.trainable(n.kind())).allMatch(n->n.input()!=null&&n.learning().reward()!=null));for(var n:second.nodes()){if(n.input()!=null)check(Engine.canWire(second.nodes(),n.input(),n.id()));for(String id:n.extraInputs())check(Engine.canWire(second.nodes(),id,n.id()));}}
    static void cableEditing()throws Exception{
        var a=node("a","Sine",null);var b=node("b","Dense","a").extras(List.of("a")).learn(Engine.Learning.defaults().reward(Engine.signal("a"))).resize(500,420);
        var edges=ConnectionEdits.cables(b);var first=edges.get(0);var second=edges.get(1);var fn=edges.get(2);Set<ConnectionEdits.Cable> locks=new HashSet<>(List.of(second,fn));
        var deleted=ConnectionEdits.remove(b,first);check(deleted.input().equals("a")&&deleted.extraInputs().isEmpty());check(ConnectionEdits.afterDelete(locks,first).contains(first));check(deleted.width()==500&&deleted.height()==420);
        var c=node("c","Sine",null);var d=node("d","Mixer","b");var nodes=List.of(a,b,c,d);var reroll=GraphRewire.rewire(nodes,new Random(2),locks);
        check(reroll.locked().size()==2);check(ConnectionEdits.cables(reroll.nodes()).containsAll(reroll.locked()));check(reroll.nodes().get(1).width()==500);
        var props=Ganglion.graphProperties(nodes,100,null);ConnectionEdits.save(props,nodes,locks);var decoded=Ganglion.decodeGraph(props).nodes();check(decoded.get(1).width()==500&&decoded.get(1).height()==420);check(ConnectionEdits.load(props,decoded).size()==2);
        try{GraphPrune.flatFirst(nodes,1,false,null,new Random(1),ConnectionEdits.endpoints(locks));throw new AssertionError("protected node");}catch(IllegalArgumentException expected){}
    }
    static void surfaceArtTest()throws Exception{
        var config=new SurfaceArt.Config(128,64,SurfaceArt.Mode.RGB,SurfaceArt.Range.FIXED,SurfaceArt.Palette.EMBER,0,1,0,1,false);
        check(SurfaceArt.Config.parse(config.encode()).equals(config));
        var node=node("art","Conv2D",null).config(3,"linear",config.encode(),false);
        var packed=SignalSurface.surface(node,List.of(new float[]{-1,1}),List.of(new int[]{2}));check(Arrays.equals(packed.shape(),new int[]{64,128,1}));
        var spec=LinearLayer.spec(node,packed.values(),packed.shape());check(Arrays.equals(spec.shape(),new int[]{64,128,3}));
        var pixels=SurfaceArt.image(new float[]{1,-1,-1,-1,1,-1,-1,-1,1},new int[]{1,3,3},config);
        check((pixels.getRGB(0,0)&0xffffff)==0xff0000&&(pixels.getRGB(1,0)&0xffffff)==0x00ff00&&(pixels.getRGB(2,0)&0xffffff)==0x0000ff);
        var spatial=SignalSurface.surface(node,List.of(new float[]{1,0,-1,1,0,-1,1,0,-1,1,0,-1}),List.of(new int[]{2,2,3}));check(Arrays.equals(spatial.shape(),new int[]{64,128,3}));check(spatial.values()[0]==1&&spatial.values()[1]==0&&spatial.values()[2]==-1);
        var layer=LinearLayer.fresh(spec,new Random(2));var smaller=node.config(3,"linear",SurfaceArt.Config.defaults().encode(),false);
        check(layer.matches(LinearLayer.spec(smaller,new float[1024],new int[]{16,64,1})));
        var large=new SurfaceArt.Config(1024,1024,SurfaceArt.Mode.RGB,SurfaceArt.Range.FIXED,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false);
        large.validate(3,1);large.validate(32,8);
        var big=node("big","Conv2D",null).config(3,"linear",large.encode(),false).wire("source").learn(Engine.Learning.defaults().config(false,.01,5));
        try(Engine engine=new Engine()){
            var source=node("source","Sine",null);var index=Map.of("source",source,"big",big);var values=new HashMap<String,float[]>();var shapes=new HashMap<String,int[]>();var errors=new HashMap<String,String>();
            float[] output=engine.evaluate(big,index,values,shapes,errors,new HashSet<>());
            check(output!=null&&output.length==1024*1024*3&&errors.isEmpty()&&engine.worker==null);
            check(Arrays.equals(shapes.get("big"),new int[]{1024,1024,3}));
            var image=SurfaceArt.image(output,shapes.get("big"),large);check(image.getWidth()==1024&&image.getHeight()==1024);
            var saved=Ganglion.graphProperties(List.of(source,big),100,null);check(Ganglion.decodeGraph(saved).nodes().get(1).file().equals(large.encode()));
            Path png=Files.createTempFile("ganglion-large-surface",".png");try{javax.imageio.ImageIO.write(image,"png",png.toFile());check(javax.imageio.ImageIO.read(png.toFile()).getWidth()==1024);}finally{Files.deleteIfExists(png);}
        }
        var six=new float[]{1,2,3,4,5,6};var c6=new SurfaceArt.Config(1,1,SurfaceArt.Mode.RGB,SurfaceArt.Range.FIXED,SurfaceArt.Palette.SPECTRUM,0,100,-3,12,false);
        var n6=node.config(24,"linear",c6.encode(),false);var all=SignalSurface.surface(n6,List.of(six),List.of(new int[]{1,1,6}));check(Arrays.equals(all.shape(),new int[]{1,1,6})&&Arrays.equals(all.values(),six));
        check(LinearLayer.spec(n6,all.values(),all.shape()).shape()[2]==24);
        try{new SurfaceArt.Config(Integer.MAX_VALUE,Integer.MAX_VALUE,SurfaceArt.Mode.RGB,SurfaceArt.Range.AUTO,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false).validate(3,1);throw new AssertionError("unaddressable array");}catch(IOException expected){}
        var props=Ganglion.graphProperties(List.of(node),100,null);check(Ganglion.decodeGraph(props).nodes().get(0).file().equals(config.encode()));
    }
    static void zoomedMonitors()throws Exception{
        var small=node("small","Dense",null);var big=node("big","Conv2D",null).resize(1500,1000);
        check(!Ganglion.monitorVisible(small,.02,6));check(Ganglion.monitorVisible(big,.02,6));check(Ganglion.monitorVisible(small,.0001,0));check(!Ganglion.monitorVisible(big,.002,6));
        var view=new Properties();view.setProperty("view.zoom",".001");view.setProperty("view.x","20");view.setProperty("view.y","40");check(Arrays.equals(Ganglion.savedView(view),new double[]{.001,20,40}));
        javax.swing.SwingUtilities.invokeAndWait(()->{
            var app=new Ganglion();try{
                app.showSignalAura=false;app.monitorPixels=6;app.minimumZoomPercent=.01;
                var cfg=new SurfaceArt.Config(2,2,SurfaceArt.Mode.RGB,SurfaceArt.Range.FIXED,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false);
                var surface=big.move(0,0).config(3,"linear",cfg.encode(),false);
                app.nodes.clear();app.nodes.add(surface);app.publish();app.engine.frame=new Engine.Frame(Map.of(surface.id(),new float[]{1,-1,-1,1,-1,-1,1,-1,-1,1,-1,-1}),Map.of(surface.id(),new int[]{2,2,3}),Map.of(),0,1);
                var canvas=app.canvas;canvas.setSize(300,200);canvas.zoom=.02;canvas.ox=40;canvas.oy=40;
                var image=new java.awt.image.BufferedImage(300,200,java.awt.image.BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();canvas.paint(graphics);graphics.dispose();
                check((image.getRGB(55,50)&0xffffff)==0xff0000);
                canvas.zoom=.001;canvas.dispatchEvent(new java.awt.event.MouseWheelEvent(canvas,java.awt.event.MouseEvent.MOUSE_WHEEL,0,0,50,50,0,false,java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL,1,1));check(canvas.zoom<.001);
            }finally{app.timer.stop();app.engine.close();}
        });
    }
    static java.util.List<java.awt.Component> descendants(java.awt.Container parent){var result=new ArrayList<java.awt.Component>();for(var child:parent.getComponents()){result.add(child);if(child instanceof java.awt.Container c)result.addAll(descendants(c));}return result;}
    static void workspaceUx()throws Exception{
        javax.swing.SwingUtilities.invokeAndWait(()->{var app=new Ganglion();try{
            check(app.libraryTabs.getTabCount()==3&&app.libraryTabs.getTitleAt(0).equals("Nodes"));app.toggleCanvasOnly();check(app.canvasOnly&&!app.libraryTabs.isVisible());app.toggleCanvasOnly();check(!app.canvasOnly&&app.libraryTabs.isVisible());
            var node=app.make("Conv2D",0,0);app.nodes.clear();app.nodes.add(node);app.publish();app.choose(node.id());
            var components=descendants(app.inspector);var mode=(javax.swing.JComboBox<?>)components.stream().filter(c->c instanceof javax.swing.JComboBox<?> combo&&combo.getItemCount()>0&&combo.getItemAt(0) instanceof SurfaceArt.Mode).findFirst().orElseThrow();
            mode.setSelectedItem(SurfaceArt.Mode.HSV);var changed=app.find(node.id());check(SurfaceArt.config(changed).mode()==SurfaceArt.Mode.HSV&&changed.units()==node.units()&&SurfaceArt.config(changed).width()==SurfaceArt.config(node).width());
            app.canvas.setSize(800,600);app.addNodeAt("Conv2D",new java.awt.geom.Point2D.Double(170,140));check(app.nodes.size()==2);var added=app.nodes.get(1);check(GraphGrowth.free(added.x(),added.y(),List.of(node),added.width(),added.height()));
        }finally{app.timer.stop();app.engine.close();}});
    }
    static void learningTempoAndPreviews()throws Exception{
        var n=node("tempo","Dense",null);check(Engine.effectiveCadence(n,5)==1);check(Engine.effectiveCadence(n,1)==5);
        try(Engine e=new Engine()){e.adaptiveLearning=false;e.learningSpeed=5;for(int i=0;i<10;i++){e.ticks=i;check(e.shouldLearn(n,new float[]{1},new int[]{1}));}}
        var cfg=new SurfaceArt.Config(128,64,SurfaceArt.Mode.RGB,SurfaceArt.Range.FIXED,SurfaceArt.Palette.SPECTRUM,0,1,0,1,false);
        float[] data=new float[128*64*3];for(int i=0;i<data.length;i+=3){data[i]=1;data[i+1]=data[i+2]=-1;}
        var image=SurfaceArt.preview(data,new int[]{64,128,3},cfg,32,32);check(image.getWidth()==32&&image.getHeight()==16&&(image.getRGB(0,0)&0xffffff)==0xff0000);
        try(var renderer=new PreviewRenderer()){renderer.preview("test",data,new int[]{64,128,3},cfg,32,32);long end=System.nanoTime()+3_000_000_000L;while(renderer.images.get("test")==null&&System.nanoTime()<end)Thread.sleep(5);check(renderer.images.get("test")!=null);check(renderer.preview("test",data,new int[]{64,128,3},cfg,32,32).getWidth()==32);}
    }
    static void reflowLayout()throws Exception{
        var a=node("a","Sine",null);var d=node("d","Delay","c");var b=node("b","Conv2D","a").extras(List.of("d")).resize(1100,700);
        var c=node("c","Dense","b").learn(Engine.Learning.defaults().reward(Engine.signal("a")));var z=node("z","Observe","c");
        var original=List.of(a,b,c,d,z);var first=GraphReflow.arrange(original,new Random(7));var second=GraphReflow.arrange(original,new Random(12));
        check(!first.nodes().equals(second.nodes()));check(first.nodes().size()==original.size());
        for(var result:List.of(first,second)){
            var map=GraphFixer.index(result.nodes());for(int i=0;i<original.size();i++){var n=original.get(i);var moved=result.nodes().get(i);check(n.move(moved.x(),moved.y()).equals(moved));}
            for(var edge:ConnectionEdits.cables(original))if(edge.port()==GraphFixer.Port.DATA&&!map.get(edge.dest()).kind().equals("Delay")){var src=map.get(edge.source());var dst=map.get(edge.dest());check(src.x()+src.width()<dst.x());}
            for(var n:result.nodes())for(var other:result.nodes())if(n!=other)check(n.x()+n.width()<=other.x()||other.x()+other.width()<=n.x()||n.y()+n.height()<=other.y()||other.y()+other.height()<=n.y());
        }
        javax.swing.SwingUtilities.invokeAndWait(()->{var app=new Ganglion();try{app.nodes.clear();app.nodes.addAll(original);app.publish();app.reflowGraph();check(ConnectionEdits.cables(app.nodes).equals(ConnectionEdits.cables(original)));app.undoReflow();check(app.nodes.equals(original));}finally{app.timer.stop();app.previewRenderer.close();app.engine.close();}});
    }
    static void automaticFeedback()throws Exception{
        var source=node("s","Sine",null).config(4,"linear","",false);
        var a=node("a","Dense","s").config(2,"linear","",false).learn(Engine.Learning.defaults().reward(Engine.signal("b")));
        var b=node("b","Dense","s").config(2,"linear","",false).learn(Engine.Learning.defaults().reward(Engine.signal("a")));
        var index=GraphFixer.index(List.of(source,a,b));
        try(Engine e=new Engine()){
            e.frame=new Engine.Frame(Map.of(),Map.of(),Map.of("a","Input unavailable","b","Input unavailable"),0,1);
            var v=new HashMap<String,float[]>();var shapes=new HashMap<String,int[]>();var errors=new HashMap<String,String>();
            check(e.evaluate(a,index,v,shapes,errors,new HashSet<>())!=null);
            check(e.evaluate(b,index,v,shapes,errors,new HashSet<>())!=null&&errors.isEmpty());
            check(e.learningStats.isEmpty()); // wait for genuine fields, not fabricated rewards
            e.frame=new Engine.Frame(Map.copyOf(v),Map.copyOf(shapes),Map.of(),0,2);
            check(e.functionsReady(a,index)&&e.functionsReady(b,index));
            v.clear();shapes.clear();errors.clear();
            var g=node("g","Gain","h").config(100,"linear","",false);var h=node("h","Gain","g").config(100,"linear","",false);
            var loop=GraphFixer.index(List.of(g,h));e.frame=new Engine.Frame(Map.of("g",new float[]{.25f,.75f}),Map.of("g",new int[]{2}),Map.of(),0,3);
            check(Arrays.equals(e.evaluate(g,loop,v,shapes,errors,new HashSet<>()),new float[]{.25f,.75f})&&errors.isEmpty());check(e.mixerWarnings.get("h").contains("Automatic one-tick"));
            v.clear();shapes.clear();errors.clear();e.frame=new Engine.Frame(Map.of(),Map.of(),Map.of(),0,4);
            check(e.evaluate(g,loop,v,shapes,errors,new HashSet<>())!=null&&errors.isEmpty());
            v.clear();shapes.clear();errors.clear();var bad=node("bad","Dense","missing");check(e.evaluate(bad,GraphFixer.index(List.of(bad)),v,shapes,errors,new HashSet<>())==null&&errors.containsKey("bad"));
        }
    }
    static void gesture(Ganglion.Canvas c,int event,int button,int mods,int x,int y){c.dispatchEvent(new java.awt.event.MouseEvent(c,event,System.currentTimeMillis(),mods,x,y,1,false,button));}
    static void connectivityAndSelection()throws Exception{
        var a=node("a","Sine",null).move(20,20);var b=node("b","Keflex",null).move(20,220);var c=node("c","Dense","a").move(350,20);var d=node("d","Dense","c").move(650,20);
        var original=List.of(a,b,c,d);
        var result=GraphConnectivity.increase(original,Set.of("c"),Set.of(),new Random(4));
        check(result.added()==1&&result.targets()==1);check(result.nodes().get(0).equals(a)&&result.nodes().get(1).equals(b)&&result.nodes().get(3).equals(d));
        check(ConnectionEdits.cables(result.nodes()).containsAll(ConnectionEdits.cables(original)));
        var all=GraphConnectivity.increase(original,Set.of(),Set.of(),new Random(8));check(all.targets()==4&&all.added()>=2);check(ConnectionEdits.cables(all.nodes()).containsAll(ConnectionEdits.cables(original)));
        var move=GraphConnectivity.changeRole(original,ConnectionEdits.cables(c).get(0),GraphFixer.Port.REWARD);check(move!=null&&move.learning().reward().equals(Engine.signal("a")));
        javax.swing.SwingUtilities.invokeAndWait(()->{var app=new Ganglion();try{
            app.nodes.clear();app.nodes.addAll(original);app.publish();app.choose(null);var canvas=app.canvas;canvas.setSize(1000,600);canvas.zoom=1;canvas.ox=0;canvas.oy=0;
            int shift=java.awt.event.InputEvent.SHIFT_DOWN_MASK,press=java.awt.event.MouseEvent.MOUSE_PRESSED,release=java.awt.event.MouseEvent.MOUSE_RELEASED,drag=java.awt.event.MouseEvent.MOUSE_DRAGGED,left=1,middle=2;
            gesture(canvas,press,left,shift,100,40);gesture(canvas,release,left,shift,100,40);gesture(canvas,press,left,shift,100,240);gesture(canvas,release,left,shift,100,240);check(app.selectedNodes.equals(Set.of("a","b")));
            gesture(canvas,press,left,shift,320,5);gesture(canvas,drag,0,shift,900,190);gesture(canvas,release,left,shift,900,190);check(app.selectedNodes.equals(Set.of("a","b","c","d")));
            gesture(canvas,press,left,0,100,40);gesture(canvas,drag,0,0,130,70);gesture(canvas,release,left,0,130,70);check(app.find("a").x()==50&&app.find("d").x()==680);
            app.choose("c");canvas.wire="a";var before=List.copyOf(app.nodes);gesture(canvas,press,middle,0,380,94);gesture(canvas,drag,0,0,400,114);gesture(canvas,release,middle,0,400,114);check(app.nodes.equals(before)&&app.selectedNodes.equals(Set.of("c"))&&canvas.ox==20&&canvas.oy==20&&"a".equals(canvas.wire));
            app.increaseConnectivity();check(ConnectionEdits.cables(app.nodes).size()==ConnectionEdits.cables(before).size()+1);app.undoWiring();check(app.nodes.equals(before));
        }finally{app.timer.stop();app.previewRenderer.close();app.engine.close();}});
    }
    static void bulkInspector()throws Exception{
        javax.swing.SwingUtilities.invokeAndWait(()->{var app=new Ganglion();try{
            var a=node("a","Dense",null).config(12,"linear","",false);var b=node("b","Dense",null).config(24,"linear","",false).learn(Engine.Learning.defaults().config(false,.03,5));var c=node("c","Conv1D",null);
            app.nodes.clear();app.nodes.addAll(List.of(a,b,c));app.publish();app.chooseNodes(List.of("a","b"));
            check(BulkInspector.common(List.of(a,b),Engine.Node::units)==null);
            BulkInspector.apply(app,List.of(a,b),n->n.config(48,n.activation(),n.file(),n.ingest()));
            check(app.find("a").units()==48&&app.find("b").units()==48&&app.find("c").equals(c));
            check(app.find("b").learning().equals(b.learning())&&app.selectedNodes.equals(Set.of("a","b")));
            check(GraphFixer.Port.values().length==3);
            check(!Ganglion.graphProperties(app.nodes,100,null).containsKey("0.function"));
        }finally{app.timer.stop();app.previewRenderer.close();app.engine.close();}});
    }
    public static void main(String[] args)throws Exception{
        bulkInspector();
        selfImprovement();
        condensationAndHistory();
        connectivityAndSelection();
        automaticFeedback();
        reflowLayout();
        learningTempoAndPreviews();
        workspaceUx();
        zoomedMonitors();
        surfaceArtTest();
        cableEditing();
        rewireTest();
        surfaceTest();
        environment();
        randomGraphs();
        graphRepair();
        microphoneMixerWiring();
        recurrentGraphs();
        delayHistories();
        repeatNodes();
        graphGrowth();
        graphPrune();
        flatPrune();
        radialGrowth();
        fastTransport();
        localLinear();
        adaptiveLearning();
        signalAura();
        webcamAudio();
        check(Arrays.equals(Engine.mix(List.of(new float[]{.5f,-.5f},new float[]{-.5f,.5f})),new float[]{0,0}));
        check(node("new","Dense",null).learning().enabled());check(!node("source","Sine",null).learning().enabled());
        var noLearning=new RandomGraph(new Random(4)::nextDouble).generate(new RandomGraph.Options(4,50,100,false,"Microphone"));
        check(noLearning.nodes().stream().filter(n->Engine.trainable(n.kind())).allMatch(n->!n.learning().enabled()&&n.learning().reward()!=null&&n.learning().mutation()!=null));
        microphoneDevices();
        continuousMicrophoneAudio();
        audioFileNodes();
        playbackPacing();
        mixerOutputRouting();
        projectArchive();
        recoveryArchive();
        multiInput();
        autoSonifyingMixer();
        activityMixing();
        resilientMixer();
        streamingAudio();
        try(Engine runtime=new Engine()){
            Engine.Node arg=node("arg","Function Input",null),gain=node("gain","Gain","arg").config(200,"linear","",false),obs=node("obs","Observe","gain");
            Map<String,Engine.Node> graph=Map.of("arg",arg,"gain",gain,"obs",obs);
            check(Arrays.equals(runtime.invoke(Engine.signal("obs"),new float[]{1,2,3},new int[]{3},graph,new HashSet<>()),new float[]{2,4,6}));
            check(Engine.canLearningFunction(List.of(obs,node("target","Dense",null)),Engine.signal("obs"),"target"));

            check(Engine.remapRef("signal:obs",Map.of("obs","new")).equals("signal:new"));
            check(Arrays.equals(Engine.fitFunctionOutput(new float[]{.5f},3),new float[]{.5f,.5f,.5f}));
        }
        Path file=Files.createTempFile("keflex-ingest-call",".bin");
        try{Files.write(file,new byte[]{1,2,3,4});try(Engine runtime=new Engine()){
            Engine.Node k=node("k","Keflex",null).config(32,"linear",file.toString(),false);
            float[] result=runtime.invoke(Engine.signal("k"),new float[]{1,2},new int[]{2},Map.of("k",k),new HashSet<>());
            check(result.length==2);check(runtime.genomes.get("k").genome.length==8);
        }}finally{Files.deleteIfExists(file);}

        javax.swing.SwingUtilities.invokeAndWait(()->{
            Ganglion app=new Ganglion();try{
                Engine.Node reward=node("reward-ui","Gain",null).move(10,10),layer=node("layer-ui","Dense",null).move(300,10);
                app.nodes.clear();app.nodes.addAll(List.of(reward,layer));app.publish();
                Ganglion.Canvas c=app.canvas;c.setSize(600,300);
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_PRESSED,0,0,164,54,1,false,java.awt.event.MouseEvent.BUTTON1));
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_RELEASED,0,0,300,116,1,false,java.awt.event.MouseEvent.BUTTON1));
                check("reward-ui".equals(app.find("layer-ui").learning().reward()));
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_PRESSED,0,0,164,54,1,false,java.awt.event.MouseEvent.BUTTON1));
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_RELEASED,0,0,300,145,1,false,java.awt.event.MouseEvent.BUTTON1));
                check("reward-ui".equals(app.find("layer-ui").learning().mutation()));
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_PRESSED,0,0,164,54,1,false,java.awt.event.MouseEvent.BUTTON1));
                c.dispatchEvent(new java.awt.event.MouseEvent(c,java.awt.event.MouseEvent.MOUSE_RELEASED,0,0,300,116,1,false,java.awt.event.MouseEvent.BUTTON1));
                check("reward-ui".equals(app.find("layer-ui").learning().reward()));
            }finally{app.timer.stop();app.engine.close();}
        });
        check(Engine.improvement(-1,-.5));check(!Engine.improvement(0,0));check(!Engine.improvement(0,Double.NaN));
        Engine.Node learner=node("learn","Dense",null), reward=node("reward","Gain",null);
        check(Engine.canLearningFunction(List.of(learner,reward),"reward","learn"));
        check(learner.learn(learner.learning().reward("reward")).learning().enabled());
        try(Engine runtime=new Engine()){
            Engine.Keflex k=new Engine.Keflex(new byte[]{1,2,3});var initial=Engine.snapshot(List.of(k));double first=k.random();k.ingest(new byte[]{4});Engine.restore(initial);check(k.random()==first);
            check(runtime.reward(learner,new float[]{.25f},new int[]{1},Map.of())==0);
        }
        Path pool=Files.createTempDirectory("ganglion-pool");try{
            Path eligible=Files.write(pool.resolve("test.bin"),new byte[]{1,2,3});
            Files.createFile(pool.resolve("empty.txt"));
            Path hidden=Files.createDirectories(pool.resolve(".git"));Files.write(hidden.resolve("ignore"),new byte[]{1});
            Path venv=Files.createDirectories(pool.resolve("customenv"));Files.writeString(venv.resolve("pyvenv.cfg"),"home=test");Files.write(venv.resolve("ignore"),new byte[]{1});
            for(int i=0;i<5;i++)check(Engine.pickRandomFile(pool,new Random(i)).equals(eligible));
            try(Engine runtime=new Engine()){
                Engine.Node random=node("random","Keflex",null).config(32,"linear",Engine.randomSpec(pool.toString()),false);
                Engine.Keflex first=runtime.keflex(random);check(first==runtime.keflex(random));check(runtime.material(random).path().equals(eligible));
                String saved=runtime.materialForSave(random);check(Engine.randomPinned(saved).equals(eligible.toString()));
                Engine.Node rerolled=random.config(32,"linear",Engine.randomSpec(pool.toString()),false);
                check(runtime.keflex(rerolled)!=first);
            }
        }finally{try(var paths=Files.walk(pool)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}





        Path genome=Files.createTempFile("ganglion-function",".bin");try{Files.write(genome,new byte[]{1,2,3,4});Engine.Node kf=node("kf","Keflex",null).config(32,"linear",genome.toString(),false);try(Engine runtime=new Engine()){float[] out=runtime.invoke("kf",new float[]{1,2,3},new int[]{3},Map.of("kf",kf),new HashSet<>());check(out.length==3);check(runtime.genomes.get("kf").genome.length==12);}}finally{Files.deleteIfExists(genome);}
        Engine.validateShape(new int[]{512,64},32768);
        try{Engine.validateShape(new int[]{512,64},512);throw new AssertionError("shape");}catch(IOException expected){}
        check(Engine.canWire(List.of(node("s","Sine",null),node("w","WAV",null)),"s","w"));
        byte[] pcm=AudioOutput.pcm(new float[]{1,-1,1,-1},new int[]{2,2},10);check(pcm.length==960);for(byte b:pcm)check(b==0);
        Path wav=Files.createTempDirectory("ganglion-rec").resolve("test.wav");try{try(AudioOutput.WavWriter w=new AudioOutput.WavWriter(wav)){w.append(pcm);}try(var in=javax.sound.sampled.AudioSystem.getAudioInputStream(wav.toFile())){check(in.getFrameLength()==480);check(in.getFormat().getSampleRate()==48000);}}finally{Files.deleteIfExists(wav);Files.deleteIfExists(wav.getParent());}
        Engine.Keflex k=new Engine.Keflex(new byte[]{(byte)255});
        check(k.random()==1-Math.scalb(1.0,-53));
        for(int size=1;size<20;size++)for(int extra=1;extra<25;extra++){byte[] old=new byte[size],other=new byte[extra];new Random(size*100+extra).nextBytes(old);new Random(extra).nextBytes(other);for(int pointer=0;pointer<size;pointer++){Engine.Keflex fast=new Engine.Keflex(old);fast.cursor.restore(new capabilities.KeflexBits.State(pointer,0,0));byte[] expected=new byte[Math.max(size,extra)];for(int j=0;j<size;j++)expected[(j+pointer)%expected.length]=old[j];for(int j=0;j<extra;j++)expected[j]^=other[j];fast.ingest(other);check(Arrays.equals(expected,fast.genome));}}
        Engine.Keflex x=new Engine.Keflex(new byte[]{1,2,3});
        check(x.next(8)==1);x.ingest(new byte[]{4});check(Arrays.equals(x.genome,new byte[]{7,1,2}));
        float[] f={1,-2,0.5f};check(Arrays.equals(f,Engine.floats(Engine.bytes(f))));
        List<Engine.Node> nodes=List.of(node("a","Gain",null),node("b","Gain","a"),node("d","Delay","b"));
        check(!Engine.canWire(nodes,"b","a"));check(Engine.canWire(nodes,"d","a"));check(Engine.canWire(nodes,"a","d"));
        try(Engine e=new Engine()){e.graph=List.of(node("s","Sine",null),node("g","Gain","s"),node("o","Observe","g"));e.running=true;
            long deadline=System.nanoTime()+3_000_000_000L;while(e.frame.ticks()==0&&System.nanoTime()<deadline)Thread.sleep(10);
            check(e.frame.errors().isEmpty());check(e.frame.values().get("o").length==4800);
        }
        System.out.println("Ganglion core tests passed");
    }
}
