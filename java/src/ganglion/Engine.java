package ganglion;

import capabilities.BodyIpc;
import capabilities.KeflexBits;
import capabilities.GraphTraversal;
import capabilities.Pcm16;
import capabilities.AudioMath;
import javax.sound.sampled.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

final class Engine implements AutoCloseable {
    record Learning(String reward,String mutation,boolean enabled,double rate,int every){
        static Learning defaults(){return new Learning(null,null,true,.01,5);}
        static Learning forKind(String kind){return defaults().config(trainable(kind),.01,5);}
        Learning reward(String id){return new Learning(id,mutation,enabled,rate,every);}
        Learning mutation(String id){return new Learning(reward,id,enabled,rate,every);}
        Learning config(boolean on,double step,int cadence){return new Learning(reward,mutation,on,step,cadence);}
    }
    record Node(String id,String kind,int x,int y,int units,String activation,String file,boolean ingest,String input,String function,boolean scalarFunction,Learning learning,List<String> extraInputs,int width,int height) {
        Node{extraInputs=List.copyOf(extraInputs);width=Math.max(154,Math.min(1600,width));height=Math.max(kind.equals("Conv2D")?180:trainable(kind)?153:100,Math.min(1200,height));}
        Node(String id,String kind,int x,int y,int units,String activation,String file,boolean ingest,String input,String function,boolean scalarFunction,Learning learning,List<String> extraInputs){this(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,learning,extraInputs,kind.equals("Conv2D")?340:154,kind.equals("Conv2D")?285:trainable(kind)?153:100);}
        Node resize(int w,int h){return new Node(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,learning,extraInputs,w,h);}
        Node(String id,String kind,int x,int y,int units,String activation,String file,boolean ingest,String input,String function,boolean scalarFunction,Learning learning){this(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,learning,List.of());}
        Node extras(List<String> ids){return new Node(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,learning,ids,width,height);}
        Node(String id,String kind,int x,int y,int units,String activation,String file,boolean ingest,String input){this(id,kind,x,y,units,activation,file,ingest,input,null,false,Learning.forKind(kind));}
        Node(String id,String kind,int x,int y,int units,String activation,String file,boolean ingest,String input,String function,boolean scalarFunction){this(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,Learning.forKind(kind));}
        Node move(int x,int y){return new Node(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,learning,extraInputs,width,height);}
        Node wire(String source){return new Node(id,kind,x,y,units,activation,file,ingest,source,function,scalarFunction,learning,extraInputs,width,height);}
        Node config(int u,String a,String f,boolean i){return new Node(id,kind,x,y,u,a,f,i,input,function,scalarFunction,learning,extraInputs,width,height);}
        Node function(String source){return new Node(id,kind,x,y,units,activation,file,ingest,input,source,scalarFunction,learning,extraInputs,width,height);}
        Node scalar(boolean scalar){return new Node(id,kind,x,y,units,activation,file,ingest,input,function,scalar,learning,extraInputs,width,height);}
        Node learn(Learning l){return new Node(id,kind,x,y,units,activation,file,ingest,input,function,scalarFunction,l,extraInputs,width,height);}
    }
    record Frame(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,String> errors,double millis,long ticks,Map<String,float[]> callableOutputs,Map<String,String> warnings){
        Frame(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,String> errors,double millis,long ticks){this(values,shapes,errors,millis,ticks,Map.of(),Map.of());}
        Frame(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,String> errors,double millis,long ticks,Map<String,float[]> callableOutputs){this(values,shapes,errors,millis,ticks,callableOutputs,Map.of());}
    }
    volatile List<Node> graph=List.of();
    volatile Frame frame=new Frame(Map.of(),Map.of(),Map.of(),0,0);
    final Map<String,float[]> callableOutputs=new HashMap<>();
    final Map<String,String> mixerWarnings=new HashMap<>();
    final Map<String,ActivityMixer> activityMixers=new HashMap<>();
    volatile boolean captureCallableActivity=true;
    void noteCallable(String id,float[] output){
        if(!captureCallableActivity||activeFrames<=0||output==null||output.length==0)return;
        // One small sample per node per block, independent of call count and tensor size.
        if(callableOutputs.containsKey(id))return;
        int count=Math.min(256,output.length);float[] sample=new float[count];
        for(int i=0;i<count;i++)sample[i]=output[(int)((long)i*output.length/count)];
        callableOutputs.put(id,sample);
    }
    volatile boolean running,closed;
    final BodyIpc.Server bodyLink=new BodyIpc.Server(BodyIpc.root());
    BodyIpc.Request bodyFrame;List<Node> bodyNodes=List.of();String bodySession="";
    float[][] bodyHistory=new float[3][];
    volatile String bodyStatus="Waiting for Genefall";
    volatile int interval=100;
    static String projectRoot(){try{return shared.RepositoryRoot.find().toString();}catch(IOException unavailable){return Path.of("").toAbsolutePath().normalize().toString();}}
    volatile String root=projectRoot(),python="";
    final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"ganglion-engine");t.setDaemon(true);return t;});
    final Map<String,Mic> microphones=new HashMap<>();
    final Map<Integer,Webcam> cameras=new HashMap<>();
    final Map<Integer,Webcam.Frame> cameraFrames=new HashMap<>();
    final Map<Integer,String> cameraErrors=new HashMap<>();
    volatile String defaultMicrophone="";
    final AudioOutput audio=new AudioOutput();
    final MixerOutputs mixerOutputs=new MixerOutputs();
    final DelayMemory delayMemory=new DelayMemory();
    final RepeatMemory repeatMemory=new RepeatMemory();
    volatile Map<String,String> repeatStatus=Map.of();
    final Map<String,Keflex> genomes=new HashMap<>();
    final Map<String,String> genomePaths=new HashMap<>();
    record Material(String key,Path path,String error){}
    final Map<String,Material> materials=new ConcurrentHashMap<>();
    static final long GENOME_LIMIT=16L*1024*1024;
    final Map<String,AudioFile> wavs=new ConcurrentHashMap<>();
    final Map<String,RawFile> rawFiles=new ConcurrentHashMap<>();
    final Map<String,SampleStream.Stamp> audioStamps=new HashMap<>();
    final Map<String,SampleStream.Read> captureBlocks=new HashMap<>();
    volatile Map<String,SampleStream.Stamp> publishedStamps=Map.of();
    record StreamStats(long blocks,long captureDropped,int queued,double workMs,double blockMs,long lateBlocks,long playbackDropped){}
    volatile StreamStats streamStats=new StreamStats(0,0,0,0,0,0,0);
    long samplePosition,lateBlocks;int activeFrames;long nextDeadline;
    volatile long resetClock;long seenReset;
    final Set<String> pythonNodes=new HashSet<>();
    final Map<String,LinearLayer> localLayers=new ConcurrentHashMap<>();
    final Random weightRandom=new Random();
    long localNanos;int localCalls;
    record LearningStats(long trials,long accepted,double baseline,double candidate,double deltaRms,String status){}
    final Map<String,LearningStats> learningStats=new ConcurrentHashMap<>();
    volatile boolean adaptiveLearning=true;
    volatile double learningSpeed=1;
    private double appliedLearningSpeed=1;
    final Map<String,AdaptiveLearning> learningPolicies=new ConcurrentHashMap<>();
    record Adaptation(int throttled,int skippedThisTick,long skippedTotal){}
    volatile Adaptation adaptation=new Adaptation(0,0,0);
    int skippedLearning;long totalSkippedLearning;
    final Random mutationRandom=new Random();
    final Set<String> activeGraphCalls=new HashSet<>();
    int graphCallDepth;
    volatile Worker worker;
    long ticks;
    record Perf(double tickMs,double pythonMs,int requests,double learnMs,int trials,double callableMs,int calls,double renderMs,double localMs,int localCalls){}
    volatile Perf perf=new Perf(0,0,0,0,0,0,0,0,0,0);
    volatile double renderMs,artRenderMs,auraRenderMs;
    long learnNanos,callableNanos;int learningTrials,functionCalls,callDepth;
    Engine(){clock.scheduleWithFixedDelay(this::tick,0,2,TimeUnit.MILLISECONDS);}
    long last;
    void tick(){
        if(closed||!running)return;
        long now=System.nanoTime();
        try {
            List<Node> nodes=graph;
            int blockMs=interval,frames=SampleStream.RATE*blockMs/1000;
            syncMicrophones(nodes);syncCameras(nodes);
            synchronized(this){if(!running||closed)return;mixerOutputs.sync(nodes);}
            if(seenReset!=resetClock){seenReset=resetClock;nextDeadline=0;}
            // Audio capture is the source clock when present. Every participating device must
            // have a complete block; a failed device is reported through its graph node.
            captureBlocks.clear();
            List<Mic> devices;
            synchronized(this){devices=List.copyOf(microphones.values());}
            // Do not consume capture samples or advance the neural clock while
            // the actual playback device is already backed up. Never block the EDT.
            boolean routeReady=mixerOutputs.ready(frames);
            if(!audio.ready(frames)||!routeReady){publishStreamStats(devices,frames,0,false);return;}
            if(!devices.isEmpty()){
                boolean ready=devices.stream().allMatch(m->m.failure!=null||m.samples.available()>=frames);
                if(!ready){publishStreamStats(devices,frames,0,false);return;}
                boolean any=devices.stream().anyMatch(m->m.failure==null);
                if(!any&&now<nextDeadline)return;
                for(Mic mic:devices)if(mic.failure==null){SampleStream.Read block=mic.samples.takeStamped(frames);if(block!=null)captureBlocks.put(mic.device,block);}
            }else if(now<nextDeadline)return;
            long quantum=blockMs*1_000_000L;
            if(nextDeadline==0||now-nextDeadline>quantum)nextDeadline=now+quantum;else nextDeadline+=quantum;
            if(!running||closed)return;
            boolean external=nodes.stream().anyMatch(n->n.kind.equals("Body Sensors")||n.kind.equals("Muscle Output"));
            bodyFrame=null;
            if(external){
                bodyFrame=bodyLink.poll();if(bodyFrame==null){bodyStatus="Waiting for Genefall sensor frame";return;}
                if(!bodySession.equals(bodyLink.session())||bodyHistory[2]==null||bodyHistory[2].length!=bodyFrame.sensors().length){bodySession=bodyLink.session();bodyHistory=new float[3][];}
                bodyHistory[0]=bodyHistory[1];bodyHistory[1]=bodyHistory[2];bodyHistory[2]=bodyFrame.sensors();bodyNodes=nodes;
            }
            last=now;activeFrames=frames;audioStamps.clear();callableOutputs.clear();mixerWarnings.clear();snapshotCameras();
            learnNanos=0;callableNanos=0;learningTrials=0;functionCalls=0;callDepth=0;localNanos=0;localCalls=0;skippedLearning=0;
            if(!adaptiveLearning||appliedLearningSpeed!=learningSpeed){learningPolicies.clear();appliedLearningSpeed=learningSpeed;}
            Worker initialWorker=worker;long initialRequestNanos=initialWorker==null?0:initialWorker.requestNanos;int initialRequests=initialWorker==null?0:initialWorker.requests;
            Map<String,Node> index=new LinkedHashMap<>();for(Node n:nodes)index.put(n.id,n);
            Map<String,float[]> values=new LinkedHashMap<>(); Map<String,int[]> shapes=new LinkedHashMap<>(); Map<String,String> errors=new LinkedHashMap<>();
            Set<String> visiting=new HashSet<>();
            Set<String> dataUsed=new HashSet<>(),functionUsed=new HashSet<>();
            for(Node n:nodes){if(n.input!=null)dataUsed.add(n.input);dataUsed.addAll(n.extraInputs);
                for(String ref:new String[]{n.function,n.learning.reward,n.learning.mutation})if(ref!=null){
                    Node f=index.get(refNode(ref));
                    if(signalRef(ref)&&f!=null&&!(providesFunction(f.kind)&&(f.kind.equals("Keflex")||f.input==null)))dataUsed.add(refNode(ref));else functionUsed.add(refNode(ref));
                }
            }
            delayMemory.prepare(nodes,blockMs,ticks);repeatMemory.prepare(nodes);
            for(Node n:nodes)if(argumentRoot(n.id,index)==null&&!(providesFunction(n.kind)&&n.input==null&&functionUsed.contains(n.id)&&!dataUsed.contains(n.id)))evaluate(n,index,values,shapes,errors,visiting);
            delayMemory.commit(ticks,values,shapes,audioStamps);
            if(bodyFrame!=null){float[] motors=new float[bodyFrame.muscles()];for(Node n:nodes)if(n.kind.equals("Muscle Output")){int[] range=bodyRange(n,motors.length);float[] v=values.get(n.id);if(v!=null&&v.length==range[1])System.arraycopy(v,0,motors,range[0],v.length);}bodyLink.respond(bodyFrame,motors);bodyStatus="Genefall · "+bodyFrame.sensors().length+" sensors / "+motors.length+" muscles";}
            Map<String,String> repeatStates=new HashMap<>();repeatMemory.states.forEach((id,s)->repeatStates.put(id,s.status()));repeatStatus=Map.copyOf(repeatStates);
            activityMixers.keySet().removeIf(id->!index.containsKey(id)||!index.get(id).kind.equals("Mixer"));
            localLayers.keySet().retainAll(index.keySet());genomes.keySet().retainAll(index.keySet());genomePaths.keySet().retainAll(index.keySet());materials.keySet().retainAll(index.keySet());learningStats.keySet().retainAll(index.keySet());
            learningPolicies.keySet().removeIf(id->!index.containsKey(id)||!index.get(id).learning.enabled);
            adaptation=new Adaptation((int)learningPolicies.values().stream().filter(s->s.multiplier>1).count(),skippedLearning,totalSkippedLearning);
            for(String id:new ArrayList<>(wavs.keySet())){Node n=index.get(id);if(n==null||!n.kind.equals("WAV")||n.input!=null){AudioFile stream=wavs.remove(id);if(stream!=null)stream.close();}}
            for(String id:new ArrayList<>(rawFiles.keySet()))if(!index.containsKey(id)){RawFile f=rawFiles.remove(id);if(f!=null)f.close();}
            Worker w=worker;
            if(w!=null&&w.alive()){for(String id:new ArrayList<>(pythonNodes))if(!index.containsKey(id)){try{w.request("DROP\t"+id);}catch(Exception ignored){}pythonNodes.remove(id);}}
            if(running&&!closed){audio.accept(values,shapes,audioStamps,activeFrames);mixerOutputs.accept(values,shapes,audioStamps,activeFrames);}else {stopMicrophones();stopCameras();}
            double work=(System.nanoTime()-now)/1e6;
            Worker measured=worker;long pythonNanos=measured==null?0:measured.requestNanos-(measured==initialWorker?initialRequestNanos:0);int requestCount=measured==null?0:measured.requests-(measured==initialWorker?initialRequests:0);
            perf=new Perf(work,pythonNanos/1e6,requestCount,learnNanos/1e6,learningTrials,callableNanos/1e6,functionCalls,renderMs,localNanos/1e6,localCalls);
            if(work>blockMs)lateBlocks++;
            publishedStamps=Map.copyOf(audioStamps);samplePosition+=frames;
            frame=new Frame(Map.copyOf(values),Map.copyOf(shapes),Map.copyOf(errors),work,++ticks,Map.copyOf(callableOutputs),Map.copyOf(mixerWarnings));
            publishStreamStats(devices,frames,work,true);
        } catch(Exception e){frame=new Frame(Map.of(),Map.of(),Map.of("runtime",e.toString()),0,ticks);}
        finally{activeFrames=0;captureBlocks.clear();}
    }
    void publishStreamStats(List<Mic> devices,int frames,double work,boolean completed){
        long dropped=devices.stream().mapToLong(m->m.samples.dropped()).sum();int queued=devices.stream().mapToInt(m->m.samples.available()).max().orElse(0);
        streamStats=new StreamStats(ticks,dropped,queued,completed?work:streamStats.workMs(),frames*1000.0/SampleStream.RATE,lateBlocks,audio.droppedBlocks);
    }
    SampleStream.Stamp currentStamp(int frames){return new SampleStream.Stamp(ticks,samplePosition,frames,SampleStream.RATE);}
    void markAudio(Node n,int frames){if(graphCallDepth==0&&activeFrames>0)audioStamps.put(n.id,currentStamp(frames));}
    int[] bodyRange(Node n,int count){int i=0,total=0,index=-1;for(Node x:bodyNodes)if(x.kind.equals(n.kind)){if(x.id.equals(n.id))index=i;i++;total++;}if(index<0||total==0)return new int[]{0,0};int first=index*count/total;return new int[]{first,(index+1)*count/total-first};}
    record Input(float[] values,int[] shape){}
    Input input(Node dest,String id,Map<String,Node> index,Map<String,float[]> values,Map<String,int[]> shapes,Map<String,String> errors,Set<String> visiting)throws IOException{
        Node source=index.get(id);if(source==null)return new Input(null,null);
        if(graphCallDepth==0&&visiting.contains(id)){
            float[] previous=frame.values.get(id);int[] dims=frame.shapes.get(id);
            if(previous==null||dims==null){int frames=activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000);dims=GraphGrowth.shape(source,index,new HashMap<>(),new HashSet<>(),frames);if(dims==null)dims=new int[]{Math.max(1,source.units)};previous=new float[arrayLength(Arrays.stream(dims).asLongStream().toArray())];}
            mixerWarnings.put(dest.id,"Automatic one-tick feedback from "+source.kind);return new Input(previous,dims);
        }
        float[] v=evaluate(source,index,values,shapes,errors,visiting);return new Input(v,shapes.get(id));
    }
    float[] evaluate(Node n,Map<String,Node> index,Map<String,float[]> values,Map<String,int[]> shapes,Map<String,String> errors,Set<String> visiting){
        if(values.containsKey(n.id))return values.get(n.id);
        if(errors.containsKey(n.id))return null;
        if(!visiting.add(n.id)){errors.put(n.id,"Instantaneous cycle");return null;}
        try{
            float[] in=null;int[] inShape=null;
            if(n.input!=null&&!Set.of("Delay","Mixer","Repeat").contains(n.kind)){
                Node upstream=index.get(n.input);
                Input data=input(n,n.input,index,values,shapes,errors,visiting);in=data.values();inShape=data.shape();
                if(in==null)throw new IOException("Input unavailable: "+(upstream==null?"missing node":upstream.kind+" · "+errors.getOrDefault(upstream.id,"no output")));
            }
            float[] out;int[] shape=null;
            switch(n.kind){
                case "Body Sensors" -> {
                    if(bodyFrame==null)throw new IOException("Waiting for Genefall body");int[] range=bodyRange(n,bodyFrame.sensors().length);if(range[1]==0)throw new IOException("No physical channels assigned");
                    out=new float[3*range[1]];for(int row=0;row<3;row++)if(bodyHistory[row]!=null)System.arraycopy(bodyHistory[row],range[0],out,row*range[1],range[1]);shape=new int[]{3,range[1]};
                }
                case "Muscle Output" -> {
                    if(bodyFrame==null)throw new IOException("Waiting for Genefall body");int[] range=bodyRange(n,bodyFrame.muscles());if(range[1]==0)throw new IOException("No muscles assigned");out=new float[range[1]];
                    if(in!=null&&in.length>0){int[] dims=inShape;int width=dims[dims.length-1],start=in.length-width;for(int j=0;j<out.length;j++)out[j]=Math.max(0,Math.min(1,in[start+j%width]));}
                }
                case "File" -> {
                    RawFile f=rawFiles.get(n.id);if(f==null||!f.path.equals(n.file)){if(f!=null){f.close();rawFiles.remove(n.id);}f=new RawFile(n.file);if(closed){f.close();throw new IOException("Engine closed");}rawFiles.put(n.id,f);}out=f.next(n.units==0?Math.max(1,activeFrames):n.units);if(n.units==0)markAudio(n,out.length);
                }
                case "Concatenate" -> {
                    ArrayList<float[]> parts=new ArrayList<>();long length=0;if(in!=null){parts.add(in);length=in.length;}
                    for(String id:n.extraInputs){Input data=input(n,id,index,values,shapes,errors,visiting);float[] v=data.values();if(v==null)throw new IOException("Concatenate input unavailable: "+errors.getOrDefault(id,"missing output"));length+=v.length;arrayLength(length);parts.add(v);}
                    if(length==0)throw new IOException("Connect an input");out=new float[arrayLength(length)];int offset=0;for(float[] v:parts){System.arraycopy(v,0,out,offset,v.length);offset+=v.length;}
                }
                case "Function Input" -> throw new IOException("Function Input is supplied by a function call");
                case "Sine" -> {int count=activeFrames>0&&graphCallDepth==0?activeFrames:n.units;out=new float[count];for(int i=0;i<count;i++)out[i]=(float)Math.sin(2*Math.PI*440*(samplePosition+i)/SampleStream.RATE);markAudio(n,count);}
                case "Webcam" -> {
                    Webcam.Config config=Webcam.Config.parse(n.file);
                    Webcam.Frame image=cameraFrames.get(config.index());
                    if(image==null)throw new IOException(cameraErrors.getOrDefault(config.index(),"Waiting for camera"));
                    out=Webcam.audio(image,config,samplePosition,activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000));markAudio(n,out.length);
                }
                case "Microphone" -> {Mic mic=microphone(n.file);if(mic==null)throw new IOException("Microphone is paused");if(mic.failure!=null)throw new IOException(mic.failure);SampleStream.Read block=captureBlocks.get(mic.device);if(block==null)throw new IOException("Waiting for complete microphone block");out=block.samples();if(graphCallDepth==0)audioStamps.put(n.id,new SampleStream.Stamp(ticks,block.firstSample(),out.length,SampleStream.RATE));}
                case "WAV" -> {
                    if(in!=null){out=in;shape=inShape;break;}
                    AudioFile w=wavs.get(n.id);
                    if(w==null||!w.path.equals(n.file)||!w.root.equals(root)||!w.python.equals(python)){
                        if(w!=null){w.close();wavs.remove(n.id);}
                        w=new AudioFile(n.file,root,python);if(closed){w.close();throw new IOException("Engine closed");}wavs.put(n.id,w);
                    }
                    try{out=w.streamFrames(activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000));markAudio(n,out.length);}
                    catch(Exception ex){w.close();wavs.remove(n.id);throw ex;}
                }
                case "Delay" -> {
                    DelayMemory.Block saved=delayMemory.read(n,ticks);
                    if(saved!=null){out=saved.values();shape=saved.shape();if(saved.audio()&&shape[0]==activeFrames)markAudio(n,shape[0]);}
                    else{
                        int frames=activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000);
                        DelayMemory.Block latest=delayMemory.latest(n.input);
                        int[] initial=latest!=null?latest.shape():GraphGrowth.shape(index.get(n.input),index,new HashMap<>(),new HashSet<>(),frames);
                        int size;if(initial==null){initial=new int[]{n.units};size=n.units;}else{long[] dims=Arrays.stream(initial).asLongStream().toArray();size=arrayLength(dims);}
                        shape=initial;out=new float[(int)size];
                        if(latest!=null&&latest.audio()&&shape[0]==activeFrames)markAudio(n,shape[0]);
                        if(graphCallDepth==0&&delayMemory.missing(n,ticks))mixerWarnings.put(n.id,"Delay history unavailable: source missed that block or the shared 128 MiB history budget was exceeded. Outputting silence, not a shorter delay.");
                    }
                }
                case "Repeat" -> {
                    if(n.input==null)throw new IOException("Connect Repeat input");
                    if(graphCallDepth>0)throw new IOException("Repeat requires a live graph clock");
                    int frames=activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000);
                    RepeatMemory.State state=repeatMemory.state(n);
                    float[] audio=null;
                    if(state.needsInput(frames)){
                        Node source=index.get(n.input);
                        Input data=input(n,n.input,index,values,shapes,errors,visiting);float[] value=data.values();
                        if(value!=null){
                            try{audio=SampleStream.sonify(value,data.shape(),frames);}
                            catch(Exception ex){mixerWarnings.put(n.id,"Repeat input cannot be sonified: "+ex.getMessage());}
                        }
                        if(audio==null)mixerWarnings.putIfAbsent(n.id,"Repeat waiting for valid input; recording paused");
                    }
                    out=state.process(audio,frames);markAudio(n,out.length);
                }
                case "Keflex" -> {
                    Keflex k=keflex(n);
                    if((n.ingest||graphCallDepth>0)&&in!=null)k.ingest(bytes(in));
                    out=new float[n.units==0?Math.max(1,activeFrames):n.units];for(int i=0;i<out.length;i++)out[i]=(float)(2*k.random()-1);if(n.units==0)markAudio(n,out.length);
                }
                case "Gain" -> {require(in);shape=inShape;out=in.clone();for(int i=0;i<out.length;i++)out[i]*=n.units/100f;}
                case "Observe" -> {require(in);out=in;shape=inShape;}
                case "Audio Fit" -> {require(in);out=SampleStream.sonify(in,inShape,activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000));markAudio(n,out.length);if(graphCallDepth==0&&audioStamps.containsKey(n.input)&&audioStamps.get(n.input).frames()==out.length)audioStamps.put(n.id,audioStamps.get(n.input));}
                case "Mixer" -> {
                    int frames=activeFrames>0?activeFrames:Math.max(1,SampleStream.RATE*interval/1000);
                    ArrayList<String> ids=new ArrayList<>();if(n.input!=null)ids.add(n.input);ids.addAll(n.extraInputs);
                    ArrayList<String> skipped=new ArrayList<>();
                    ActivityMixer.Block mix=(graphCallDepth==0?activityMixers.computeIfAbsent(n.id,k->new ActivityMixer()):new ActivityMixer()).begin(frames);int mixed=0;
                    for(String id:ids){
                        Node source=index.get(id);
                        String label=source==null?"Missing source":source.kind+" ("+id.substring(0,Math.min(8,id.length()))+")";
                        // Do not recurse through an instantaneous data cycle from a broken
                        // saved/manual connection; keep the other branches alive.
                        if(source==null||graphCallDepth>0&&dependsOn(id,n.id,index,new HashSet<>())){
                            skipped.add(label+": missing source or data cycle");mix.add(id,null);continue;
                        }
                        Input data=input(n,id,index,values,shapes,errors,visiting);float[] value=data.values();
                        if(value==null){skipped.add(label+": "+errors.getOrDefault(id,"no output"));mix.add(id,null);continue;}
                        try{
                            int[] dims=data.shape();
                            if(dims==null)throw new IOException("No tensor shape");
                            validateShape(dims,value.length);
                            float[] audio=SampleStream.sonify(value,dims,frames);
                            mix.add(id,audio);
                            mixed++;
                        }catch(Exception ex){skipped.add(label+": "+Objects.toString(ex.getMessage(),"invalid tensor"));mix.add(id,null);}
                    }
                    out=mix.finish();
                    if(mixed==0)throw new IOException(ids.isEmpty()?"Connect mixer inputs":"No usable mixer inputs: "+String.join("; ",skipped));
                    if(graphCallDepth==0&&!skipped.isEmpty())mixerWarnings.put(n.id,"Mixing "+mixed+" / "+ids.size()+" inputs. Skipped: "+String.join("; ",skipped));
                    else if(graphCallDepth==0)mixerWarnings.remove(n.id);
                    markAudio(n,out.length);
                }
                case "Audio Mix" -> {require(in);out=SampleStream.mono(in,inShape);if(graphCallDepth==0&&audioStamps.containsKey(n.input))audioStamps.put(n.id,audioStamps.get(n.input));else if(activeFrames>0&&out.length==activeFrames)markAudio(n,out.length);else throw new IOException("Audio Mix requires a preserved time axis; use Sonify for arbitrary tensors");}
                case "RMS" -> {require(in);double sum=0;for(float x:in)sum+=(double)x*x;out=new float[]{(float)Math.sqrt(sum/in.length)};}
                case "Activation" -> {require(in);shape=inShape;out=activate(n,in,shape,index);}
                case "Dense","Conv1D","Conv2D","GRU" -> {
                    require(in);int[] inputShape=inShape;
                    if(trainable(n.kind)&&(n.kind.equals("Conv2D")||!n.extraInputs.isEmpty()||inputShape.length>2&&n.kind.equals("Conv1D"))){ArrayList<float[]> parts=new ArrayList<>();ArrayList<int[]> dims=new ArrayList<>();parts.add(in);dims.add(inputShape);for(String id:n.extraInputs){Input data=input(n,id,index,values,shapes,errors,visiting);float[] v=data.values();if(v==null)throw new IOException("Extra input unavailable: "+errors.getOrDefault(id,id+" has no output"));parts.add(v);dims.add(data.shape());}Tensor combined=n.kind.equals("Conv2D")?SignalSurface.surface(n,parts,dims):SignalSurface.combine(n.kind,parts,dims);in=combined.values;inputShape=combined.shape;}
                    LinearLayer.Spec spec=n.kind.equals("GRU")?null:LinearLayer.spec(n,in,inputShape);
                    LinearLayer local=spec==null?null:localLayer(n,spec);
                    Worker w=null;Tensor result;
                    if(local!=null)result=localEval(local,in,spec);
                    else{
                        w=ensureWorker();
                        Node request=n.kind.equals("GRU")?n:n.config(n.units,"linear",n.file,n.ingest);
                        result=w.eval(request,in,inputShape);pythonNodes.add(n.id);
                    }
                    out=result.values;shape=result.shape;
                    if(!n.kind.equals("GRU"))out=graphCallDepth==0&&n.learning.enabled&&functionsReady(n,index)&&shouldLearn(n,in,inputShape)?learn(n,w,local,spec,in,inputShape,out,shape,index):activate(n,out,shape,index);
                }
                default -> throw new IOException("Unknown node "+n.kind);
            }
            for(float f:out)if(!Float.isFinite(f))throw new IOException("Nonfinite output");
            if(shape==null)shape=new int[]{out.length};validateShape(shape,out.length);
            if(graphCallDepth==0&&n.input!=null&&audioStamps.containsKey(n.input)&&(Set.of("Observe","WAV","Gain","Activation","Conv1D").contains(n.kind)||n.kind.equals("Dense")&&inShape.length>=2)){
                SampleStream.Stamp stamp=audioStamps.get(n.input);if(shape[0]==stamp.frames())audioStamps.put(n.id,stamp);
            }
            shapes.put(n.id,shape);values.put(n.id,out);if(graphCallDepth>0)noteCallable(n.id,out);return out;
        }catch(OutOfMemoryError e){errors.put(n.id,"JVM ran out of memory while evaluating "+n.kind+"; pause and reduce workload or increase heap");running=false;return null;}catch(Exception e){errors.put(n.id,Objects.toString(e.getMessage(),e.toString()));return null;}
        finally{visiting.remove(n.id);}
    }
    Worker ensureWorker()throws IOException{
        Worker w=worker;
        if(w==null||!w.alive()||!w.root.equals(root)||!w.python.equals(python)){
            if(w!=null)w.close();pythonNodes.clear();w=new Worker(root,python);worker=w;
            if(closed){w.close();throw new IOException("Engine closed");}
        }
        return w;
    }
    LinearLayer localLayer(Node n,LinearLayer.Spec spec)throws Exception{
        LinearLayer old=localLayers.get(n.id);
        if(old!=null&&old.matches(spec))return old;
        // The threshold selects a backend, never rejects a native spatial tensor.
        boolean nativeRequired=n.kind.equals("Conv2D")||spec.shape().length==3||(long)spec.rows()*spec.channels()>262144L||(long)spec.rows()*spec.units()>262144L||spec.count()>LinearLayer.MAX_WEIGHTS||n.units>1024;
        if(!nativeRequired&&spec.operations()>LinearLayer.LOCAL_OPS)return null;
        if(old!=null)localLayers.remove(n.id);
        LinearLayer layer=null;
        if(pythonNodes.contains(n.id)){
            Worker w=ensureWorker();
            if(Boolean.FALSE.equals(w.linearExchange))return null;
            Path file=Files.createTempFile("ganglion-linear-",".raw");
            try{
                String key;
                try{key=w.request("EXPORT_LINEAR\t"+n.id+"\t"+GraphArchive.pathArg(file));w.linearExchange=true;}
                catch(IOException ex){if(ex.getMessage().contains("unknown request")){w.linearExchange=false;return null;}throw ex;}
                if(key.equals(spec.key()))layer=LinearLayer.read(file,spec);
                w.request("DROP\t"+n.id);pythonNodes.remove(n.id);
            }finally{Files.deleteIfExists(file);}
        }
        if(layer==null)layer=LinearLayer.fresh(spec,weightRandom);
        localLayers.put(n.id,layer);return layer;
    }
    Tensor localEval(LinearLayer layer,float[] input,LinearLayer.Spec spec)throws IOException{
        long start=System.nanoTime();localCalls++;try{return layer.evaluate(input,spec);}finally{localNanos+=System.nanoTime()-start;}
    }
    Tensor localTrial(LinearLayer layer,float[] input,LinearLayer.Spec spec,int start,float[] delta)throws IOException{
        long time=System.nanoTime();localCalls++;try{return layer.trial(input,spec,start,delta);}finally{localNanos+=System.nanoTime()-time;}
    }
    // Blank is the original/default Random file mode. The token forces a fresh interpreter.
    static boolean randomMaterial(String spec){return spec.isBlank()||spec.startsWith("random|");}
    static String randomSpec(String folder){return "random|"+UUID.randomUUID()+"|"+folder+"|";}
    static String randomFolder(String spec){return spec.startsWith("random|")?spec.split("\\|",-1)[2]:"";}
    static String randomPinned(String spec){if(!spec.startsWith("random|"))return "";String[] p=spec.split("\\|",-1);return p.length==4?p[3]:"";}
    String materialKey(Node n){return n.file+(randomMaterial(n.file)&&randomFolder(n.file).isBlank()?"|root="+root:"");}
    Material material(Node n){Material m=materials.get(n.id);return m!=null&&m.key.equals(materialKey(n))?m:null;}
    String materialForSave(Node n){
        Material m=material(n);
        if(!randomMaterial(n.file)||m==null||m.path==null||m.error!=null)return n.file;
        return "random|saved|"+randomFolder(n.file)+"|"+m.path;
    }
    Path defaultPool(){return Path.of(root).resolve("src");}
    static Path pickRandomFile(Path pool,Random random)throws IOException{
        Path base=pool.toAbsolutePath().normalize();
        if(!Files.isDirectory(base))throw new IOException("Random file pool not found: "+base+"; choose a folder");
        final Path[] chosen={null};final long[] eligible={0},visited={0};
        Files.walkFileTree(base,EnumSet.noneOf(FileVisitOption.class),32,new SimpleFileVisitor<Path>(){
            void limit()throws IOException{if(++visited[0]>100000)throw new IOException("Random file pool exceeds 100,000 entries; choose a smaller folder");}
            @Override public FileVisitResult preVisitDirectory(Path dir,java.nio.file.attribute.BasicFileAttributes attr)throws IOException{
                limit();if(!dir.equals(base)){
                    String name=dir.getFileName().toString().toLowerCase(Locale.ROOT);
                    if(name.startsWith(".")||Set.of("venv","virtualenv","env","__pycache__","node_modules","secrets","credentials").contains(name)||Files.isRegularFile(dir.resolve("pyvenv.cfg"))||Files.isHidden(dir))return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes attr)throws IOException{
                limit();String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
                if(attr.isRegularFile()&&attr.size()>0&&attr.size()<=GENOME_LIMIT&&!name.startsWith(".")&&!Files.isHidden(file)&&!name.contains("credential")&&!name.contains("secret")&&!name.endsWith(".pem")&&!name.endsWith(".key")){
                    if(random.nextLong(++eligible[0])==0)chosen[0]=file;
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path file,IOException ex)throws IOException{limit();return FileVisitResult.CONTINUE;}
        });
        if(chosen[0]==null)throw new IOException("No readable nonempty files up to 16 MiB in "+base);
        return chosen[0];
    }
    Keflex keflex(Node n)throws IOException{
        String key=materialKey(n);Keflex k=genomes.get(n.id);
        if(k!=null&&Objects.equals(genomePaths.get(n.id),key))return k;
        Material previous=material(n);
        if(previous!=null&&previous.error!=null)throw new IOException(previous.error);
        Path p=null;
        try{
            if(randomMaterial(n.file)){
                String folder=randomFolder(n.file),pinned=randomPinned(n.file);
                p=pinned.isBlank()?pickRandomFile(folder.isBlank()?defaultPool():Path.of(folder),new Random()):Path.of(pinned);
            }else p=Path.of(n.file);
            long size=Files.size(p);
            if(size<1||size>GENOME_LIMIT)throw new IOException("Genome must be 1 byte to 16 MiB: "+p);
            k=new Keflex(Files.readAllBytes(p));genomes.put(n.id,k);genomePaths.put(n.id,key);
            materials.put(n.id,new Material(key,p,null));return k;
        }catch(IOException|RuntimeException ex){
            String message="Keflex material: "+Objects.toString(ex.getMessage(),ex.toString())+" (choose a file/folder or reroll)";
            materials.put(n.id,new Material(key,p,message));throw new IOException(message,ex);
        }
    }
    boolean shouldLearn(Node n,float[] input,int[] shape){
        int cadence=effectiveCadence(n,learningSpeed);if(!learningDue(n,ticks,cadence))return false;
        if(!adaptiveLearning){learningPolicies.remove(n.id);return true;}
        AdaptiveLearning policy=learningPolicies.computeIfAbsent(n.id,id->new AdaptiveLearning());
        boolean due=policy.due(n,ticks,input,shape);
        if(!due){skippedLearning++;totalSkippedLearning++;}
        return due;
    }
    static int effectiveCadence(Node n,double speed){return (int)Math.max(1,Math.min(Integer.MAX_VALUE,Math.round(n.learning.every/Math.max(Double.MIN_NORMAL,speed))));}
    static boolean learningDue(Node n,long ticks){return learningDue(n,ticks,n.learning.every);}
    static boolean learningDue(Node n,long ticks,int cadence){return Math.floorMod(ticks,cadence)==Math.floorMod(n.id.hashCode(),cadence);}
    static boolean trainable(String kind){return Set.of("Dense","Conv1D","Conv2D").contains(kind);}
    static boolean canLearningFunction(List<Node> nodes,String source,String dest){
        Node s=null,d=null;for(Node n:nodes){if(n.id.equals(refNode(source)))s=n;if(n.id.equals(dest))d=n;}
        return s!=null&&d!=null&&trainable(d.kind)&&(signalRef(source)||!source.equals(dest)&&providesFunction(s.kind));
    }
    // Ingest allocates a new byte array; a snapshot can retain the old immutable array.
    record KeflexState(Keflex instance,byte[] genome,KeflexBits.State cursor){
        void restore(){instance.genome=genome;instance.cursor.restore(cursor);}
    }
    void collectFunction(String id,Map<String,Node> index,Set<String> seen,List<Keflex> result)throws IOException{
        if(id==null||!seen.add(id))return;
        if(signalRef(id)){String target=refNode(id);Node f=index.get(target);if(argumentRoot(target,index)!=null){collectGraph(target,index,seen,result);return;}if(f!=null&&providesFunction(f.kind)&& (f.kind.equals("Keflex")||f.input==null))collectFunction(target,index,seen,result);return;}
        Node n=index.get(id);
        if(n==null)throw new IOException("Missing callable function");
        if(n.kind.equals("Keflex")){Keflex k=keflex(n);if(!result.contains(k))result.add(k);}
        if(n.kind.equals("Activation"))collectFunction(n.function,index,seen,result);
    }
    void collectGraph(String id,Map<String,Node> index,Set<String> seen,List<Keflex> result)throws IOException{
        if(id==null||!seen.add("graph:"+id))return;Node n=index.get(id);if(n==null)throw new IOException("Missing graph node");
        if(n.kind.equals("Keflex")){Keflex k=keflex(n);if(!result.contains(k))result.add(k);}
        collectFunction(n.function,index,seen,result);
        collectGraph(n.input,index,seen,result);
    }
    static List<KeflexState> snapshot(List<Keflex> instances){
        return instances.stream().map(k->new KeflexState(k,k.genome,k.cursor.state())).toList();
    }
    static void restore(List<KeflexState> states){for(KeflexState state:states)state.restore();}
    static double rms(float[] values){double sum=0;for(float x:values)sum+=(double)x*x;return Math.sqrt(sum/Math.max(1,values.length));}
    double reward(Node n,float[] output,int[] shape,Map<String,Node> index)throws IOException{
        if(n.learning.reward==null)return -Math.abs(rms(output)-.25);
        float[] r=invokeRaw(n.learning.reward,output,shape,index,new HashSet<>());
        double sum=0;for(float x:r){if(!Float.isFinite(x))throw new IOException("Reward is nonfinite");sum+=x;}
        return sum/r.length;
    }
    static boolean improvement(double baseline,double candidate){return Double.isFinite(baseline)&&Double.isFinite(candidate)&&candidate>baseline+1e-9;}
    float[] learn(Node n,Worker w,LinearLayer local,LinearLayer.Spec spec,float[] input,int[] inputShape,float[] raw,int[] shape,Map<String,Node> index)throws IOException{
        long start=System.nanoTime();learningTrials++;LearningStats before=learningStats.get(n.id);
        try{return learnImpl(n,w,local,spec,input,inputShape,raw,shape,index);}finally{
            learnNanos+=System.nanoTime()-start;
            AdaptiveLearning policy=learningPolicies.get(n.id);
            if(adaptiveLearning&&policy!=null){LearningStats after=learningStats.get(n.id);policy.completed(ticks,effectiveCadence(n,learningSpeed),after!=null&&after.accepted()>(before==null?0:before.accepted()));}
        }
    }
    float[] learnImpl(Node n,Worker w,LinearLayer local,LinearLayer.Spec spec,float[] input,int[] inputShape,float[] raw,int[] shape,Map<String,Node> index)throws IOException{
        LearningStats old=learningStats.getOrDefault(n.id,new LearningStats(0,0,0,0,0,"Ready"));
        List<KeflexState> initial=List.of();
        try{
            if(n.learning.rate<=0||!Double.isFinite(n.learning.rate)||n.learning.rate>1)throw new IOException("Invalid mutation step");
            int start;float[] weights;
            if(local!=null){LinearLayer.Sample sample=local.sample(mutationRandom);start=sample.start();weights=sample.values();}
            else{String[] sample=w.request("SAMPLE\t"+n.id).split("\t",2);start=Integer.parseInt(sample[0]);weights=floats(Base64.getDecoder().decode(sample[1]));}
            if(weights.length<1||weights.length>128)throw new IOException("Invalid mutation sample");
            float[] delta;
            if(n.learning.mutation!=null)delta=invoke(n.learning.mutation,weights,new int[]{weights.length},index,new HashSet<>());
            else{delta=new float[weights.length];for(int i=0;i<delta.length;i++)delta[i]=(float)mutationRandom.nextGaussian();}
            for(int i=0;i<delta.length;i++){if(!Float.isFinite(delta[i]))throw new IOException("Mutation is nonfinite");delta[i]=(float)(Math.max(-1,Math.min(1,delta[i]))*n.learning.rate);}
            List<Keflex> instances=new ArrayList<>();Set<String> seen=new HashSet<>();
            collectFunction(n.function,index,seen,instances);collectFunction(n.learning.reward,index,seen,instances);
            initial=snapshot(instances);
            float[] baseline=activate(n,raw,shape,index);double baselineScore=reward(n,baseline,shape,index);
            List<KeflexState> baselineState=snapshot(instances);
            restore(initial);
            Tensor trial=local==null?w.trial(n,input,inputShape,start,delta):localTrial(local,input,spec,start,delta);
            if(!Arrays.equals(shape,trial.shape))throw new IOException("Trial shape changed");
            float[] candidate=activate(n,trial.values,shape,index);double candidateScore=reward(n,candidate,shape,index);
            boolean accept=improvement(baselineScore,candidateScore)&&rms(delta)>0;
            if(accept){if(local!=null)local.apply(start,delta);else w.request("APPLY\t"+n.id+"\t"+start+"\t"+Base64.getEncoder().encodeToString(bytes(delta)));}
            else restore(baselineState);
            learningStats.put(n.id,new LearningStats(old.trials+1,old.accepted+(accept?1:0),baselineScore,candidateScore,rms(delta),accept?"Accepted":"Rejected"));
            return accept?candidate:baseline;
        }catch(Exception ex){
            restore(initial);
            learningStats.put(n.id,new LearningStats(old.trials,old.accepted,old.baseline,old.candidate,old.deltaRms,"Learning error: "+Objects.toString(ex.getMessage(),ex.toString())));
            return activate(n,raw,shape,index);
        }
    }
    // A data output is also a function reference. Explicit argument roots make whole patches callable.
    static boolean signalRef(String ref){return ref!=null&&ref.startsWith("signal:");}
    static String refNode(String ref){return signalRef(ref)?ref.substring(7):ref;}
    static String signal(String id){return "signal:"+id;}
    static String remapRef(String ref,Map<String,String> ids){String mapped=ids.get(refNode(ref));return mapped==null?null:signalRef(ref)?signal(mapped):mapped;}
    static String argumentRoot(String id,Map<String,Node> index){
        Set<String> seen=new HashSet<>();
        for(Node n=index.get(id);n!=null&&seen.add(n.id);n=index.get(n.input)){
            if(n.kind.equals("Function Input"))return n.id;
            if(n.input==null||n.kind.equals("Delay"))return null;
        }
        return null;
    }
    float[] invokeGraph(String id,float[] in,int[] shape,Map<String,Node> index,Set<String> stack)throws IOException{
        Node target=index.get(id);if(target==null)throw new IOException("Missing function graph");
        String root=argumentRoot(id,index);
        // Keflex always accepts its argument through ingest, even from its ordinary output.
        if(root==null&&providesFunction(target.kind)&&(target.kind.equals("Keflex")||target.input==null))
            return invokeRaw(id,in,shape,index,stack);
        if(root==null){
            float[] value=frame.values.get(id);
            if(value==null)return in.clone();
            return SignalSurface.transfer(value,frame.shapes.get(id),in,shape);
        }
        if(!activeGraphCalls.add(id))return previousFunction(id,in,shape);
        graphCallDepth++;
        try{
            Map<String,float[]> values=new LinkedHashMap<>();values.put(root,in);
            Map<String,int[]> shapes=new LinkedHashMap<>();shapes.put(root,shape);
            Map<String,String> errors=new LinkedHashMap<>();
            float[] result=evaluate(target,index,values,shapes,errors,new HashSet<>());
            if(result==null)throw new IOException("Graph function: "+errors.getOrDefault(id,"no result"));
            return result;
        }finally{graphCallDepth--;activeGraphCalls.remove(id);}
    }
    static float[] fitFunctionOutput(float[] values,int length)throws IOException{
        if(values.length==0)throw new IOException("Empty function output");
        if(values.length==length)return values;
        if(values.length==1){float[] result=new float[length];Arrays.fill(result,values[0]);return result;}
        return AudioMath.fitEndpoints(values,length);
    }
    static boolean providesFunction(String kind){return Set.of("Activation","Gain","Keflex").contains(kind);}
    static boolean acceptsFunction(String kind){return Set.of("Dense","Conv1D","Conv2D","Activation").contains(kind);}
    static boolean canFunction(List<Node> nodes,String source,String dest){
        Map<String,Node> map=new HashMap<>();for(Node n:nodes)map.put(n.id,n);
        Node s=map.get(refNode(source)),d=map.get(dest);
        if(s==null||d==null||!acceptsFunction(d.kind))return false;
        if(signalRef(source))return true;
        if(!providesFunction(s.kind))return false;
        Set<String> seen=new HashSet<>();
        for(Node n=s;n!=null;n=signalRef(n.function)?null:map.get(n.function)){if(n.id.equals(dest)||!seen.add(n.id))return false;}
        return true;
    }
    boolean delayedSignal(String ref,Map<String,Node> index){if(!signalRef(ref))return false;Node f=index.get(refNode(ref));return f!=null&&argumentRoot(f.id,index)==null&&!(providesFunction(f.kind)&&(f.kind.equals("Keflex")||f.input==null));}
    boolean signalReady(String ref,Map<String,Node> index){return !delayedSignal(ref,index)||frame.values.containsKey(refNode(ref));}
    boolean functionsReady(Node n,Map<String,Node> index){boolean ready=signalReady(n.function,index)&&signalReady(n.learning.reward,index)&&signalReady(n.learning.mutation,index);if(!ready)mixerWarnings.put(n.id,"Learning waiting for previous-tick function field");return ready;}
    float[] activate(Node n,float[] in,int[] shape,Map<String,Node> index)throws IOException{
        if(n.function==null)return trainable(n.kind)?in:builtin(n.activation,in,shape);
        if(!signalReady(n.function,index)){if(graphCallDepth==0)mixerWarnings.put(n.id,"Feedback activation warming up; passing through until its previous-tick field is available");return in;}
        return invoke(n.function,in,shape,index,new HashSet<>());
    }
    float[] invoke(String id,float[] in,int[] shape,Map<String,Node> index,Set<String> stack)throws IOException{
        return fitFunctionOutput(invokeRaw(id,in,shape,index,stack),in.length);
    }
    float[] invokeRaw(String id,float[] in,int[] shape,Map<String,Node> index,Set<String> stack)throws IOException{
        boolean outer=callDepth++==0;long start=outer?System.nanoTime():0;if(outer)functionCalls++;
        try{return invokeRawImpl(id,in,shape,index,stack);}finally{callDepth--;if(outer)callableNanos+=System.nanoTime()-start;}
    }
    float[] previousFunction(String id,float[] in,int[] shape){float[] field=frame.values.get(refNode(id));int[] dims=frame.shapes.get(refNode(id));if(field==null){field=frame.callableOutputs.get(refNode(id));dims=null;}return field==null?in.clone():SignalSurface.transfer(field,dims,in,shape);}
    float[] invokeRawImpl(String id,float[] in,int[] shape,Map<String,Node> index,Set<String> stack)throws IOException{
        if(signalRef(id)){if(!stack.add(id))return previousFunction(id,in,shape);try{return invokeGraph(refNode(id),in,shape,index,stack);}finally{stack.remove(id);}}
        Node f=index.get(id);if(f==null||!providesFunction(f.kind))throw new IOException("Activation function unavailable");
        if(!stack.add(id))return previousFunction(id,in,shape);
        try {
            float[] result=switch(f.kind){
                case "Activation" -> f.function==null?builtin(f.activation,in,shape):invokeRaw(f.function,in,shape,index,stack);
                case "Gain" -> {float[] out=in.clone();for(int i=0;i<out.length;i++)out[i]*=f.units/100f;yield out;}
                case "Keflex" -> {
                    Keflex k=keflex(f);float[] out=new float[in.length];
                    if(f.scalarFunction){
                        if((long)Math.max(k.genome.length,4)*in.length>32L*1024*1024)throw new IOException("Keflex scalar activation exceeds 32 MiB of genome work per call; use tensor mode or fewer values/a smaller genome");
                        for(int i=0;i<in.length;i++){k.ingest(bytes(new float[]{in[i]}));out[i]=(float)(2*k.random()-1);}
                    }else{k.ingest(bytes(in));for(int i=0;i<out.length;i++)out[i]=(float)(2*k.random()-1);}
                    yield out;
                }
                default -> throw new IOException("Unsupported function "+f.kind);
            };
            noteCallable(id,result);return result;
        }finally{stack.remove(id);}
    }
    static final List<String> FUNCTIONS=List.of("linear","relu","tanh","sigmoid","softmax","sin","cos","abs","square","softplus","swish");
    static float[] builtin(String name,float[] in,int[] shape)throws IOException{
        float[] out=in.clone();
        if(name.equals("softmax")){
            int width=shape[shape.length-1];
            for(int start=0;start<in.length;start+=width){
                float max=-Float.MAX_VALUE;for(int j=start;j<start+width;j++)max=Math.max(max,in[j]);
                double sum=0;for(int j=start;j<start+width;j++){out[j]=(float)Math.exp((double)in[j]-max);sum+=out[j];}
                for(int j=start;j<start+width;j++)out[j]/=(float)sum;
            }
            return out;
        }
        for(int i=0;i<in.length;i++){double x=in[i];out[i]=(float)switch(name){
            case "linear"->x;case "relu"->Math.max(0,x);case "tanh"->Math.tanh(x);case "sigmoid"->1/(1+Math.exp(-x));
            case "sin"->Math.sin(x);case "cos"->Math.cos(x);case "abs"->Math.abs(x);case "square"->x*x;
            case "softplus"->Math.max(0,x)+Math.log1p(Math.exp(-Math.abs(x)));case "swish"->x/(1+Math.exp(-x));
            default->throw new IOException("Unknown activation "+name);
        };}
        return out;
    }
    record Tensor(float[] values,int[] shape){}
    static int arrayLength(long... dimensions)throws IOException{long product=1;for(long dim:dimensions){if(dim<1||product>(Integer.MAX_VALUE-8L)/dim)throw new IOException("Dimensions exceed Java array addressing: "+Arrays.toString(dimensions));product*=dim;}return (int)product;}
    static void validateShape(int[] shape,int length)throws IOException{
        if(shape.length<1||shape.length>4)throw new IOException("Invalid rank");
        long product=1;for(int dim:shape){if(dim<1||product>Integer.MAX_VALUE/(long)dim)throw new IOException("Tensor dimensions exceed Java array addressing: "+Arrays.toString(shape));product*=dim;}
        if(product!=length)throw new IOException("Shape "+Arrays.toString(shape)+" does not match "+length+" values");
    }
    static float[] mix(List<float[]> inputs)throws IOException{
        if(inputs.isEmpty())throw new IOException("Connect audio inputs");
        float[] result=new float[inputs.get(0).length];
        for(float[] input:inputs){if(input.length!=result.length)throw new IOException("Mixer needs equal block lengths");for(int i=0;i<result.length;i++)result[i]+=input[i]/inputs.size();}
        return result;
    }
    static void require(float[] in)throws IOException{if(in==null||in.length==0)throw new IOException("Connect an input");}
    static byte[] bytes(float[] x){ByteBuffer b=ByteBuffer.allocate(Math.multiplyExact(x.length,4)).order(ByteOrder.LITTLE_ENDIAN);b.asFloatBuffer().put(x);return b.array();}
    static float[] floats(byte[] data)throws IOException{if(data.length%4!=0)throw new IOException("Bad tensor payload");FloatBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();float[] x=new float[b.remaining()];b.get(x);return x;}
    static boolean canWire(List<Node> nodes,String source,String dest){
        Map<String,Node> map=new HashMap<>();for(Node n:nodes)map.put(n.id,n);
        Node d=map.get(dest);if(d==null||!map.containsKey(source))return false;
        if(Set.of("Sine","Microphone","Webcam","Function Input","File","Body Sensors").contains(d.kind)||map.get(source).kind.equals("Muscle Output"))return false;
        if(d.kind.equals("Delay"))return true;
        return !dependsOn(source,dest,map,new HashSet<>());
    }
    static List<String> dataDependencies(Node n){
        if(n==null||n.kind.equals("Delay"))return List.of();
        if(n.input==null)return n.extraInputs;
        if(n.extraInputs.isEmpty())return List.of(n.input);
        var result=new ArrayList<String>(n.extraInputs.size()+1);result.add(n.input);result.addAll(n.extraInputs);return result;
    }
    static boolean dependsOn(String id,String target,Map<String,Node> map,Set<String> seen){
        return GraphTraversal.reaches(id,target,seen,key->dataDependencies(map.get(key)));
    }
    synchronized void syncCameras(List<Node> nodes){
        if(!running||closed){stopCameras();return;}
        Set<Integer> needed=new HashSet<>();
        for(Node n:nodes)if(n.kind.equals("Webcam"))try{needed.add(Webcam.Config.parse(n.file).index());}catch(IllegalArgumentException ignored){}
        for(int index:new ArrayList<>(cameras.keySet())){
            Webcam cam=cameras.get(index);if(!needed.contains(index)||!cam.root.equals(root)||!cam.python.equals(python)){cameras.remove(index).close();}
        }
        for(int index:needed)cameras.computeIfAbsent(index,k->new Webcam(k,root,python));
    }
    synchronized void snapshotCameras(){
        cameraFrames.clear();cameraErrors.clear();
        for(var entry:cameras.entrySet())try{cameraFrames.put(entry.getKey(),entry.getValue().frame());}catch(IOException ex){cameraErrors.put(entry.getKey(),ex.getMessage());}
    }
    synchronized Webcam.Frame cameraPreview(int index){Webcam camera=cameras.get(index);return camera==null?null:camera.latest;}
    synchronized Webcam camera(int index){return cameras.get(index);}
    synchronized String cameraStatus(int index){Webcam camera=cameras.get(index);return camera==null?"Camera idle · run graph or test camera":camera.status();}
    synchronized void retryCamera(int index){Webcam camera=cameras.remove(index);if(camera!=null)camera.close();}
    synchronized void stopCameras(){for(Webcam camera:cameras.values())camera.close();cameras.clear();}
    synchronized void syncMicrophones(List<Node> nodes){
        if(!running||closed){stopMicrophones();return;}
        Set<String> needed=new HashSet<>();for(Node n:nodes)if(n.kind.equals("Microphone"))needed.add(effectiveMicrophone(n.file));
        for(String id:new ArrayList<>(microphones.keySet()))if(!needed.contains(id)){microphones.remove(id).stop();}
        for(String id:needed)microphones.computeIfAbsent(id,Mic::new).start();
    }
    String effectiveMicrophone(String selection){return Microphones.effective(selection,defaultMicrophone);}
    synchronized Mic microphone(String id){return microphones.get(effectiveMicrophone(id));}
    synchronized void stopMicrophones(){for(Mic mic:microphones.values())mic.stop();microphones.clear();}
    synchronized void retryMicrophone(String id){Mic old=microphones.remove(effectiveMicrophone(id));if(old!=null)old.stop();}
    void pause(){running=false;resetClock++;stopMicrophones();stopCameras();mixerOutputs.close();audio.stopListening();}
    @Override public void close(){closed=true;running=false;stopMicrophones();stopCameras();mixerOutputs.close();audio.close();clock.shutdownNow();for(AudioFile stream:wavs.values())stream.close();wavs.clear();for(RawFile f:rawFiles.values())f.close();rawFiles.clear();Worker w=worker;if(w!=null)w.close();}
    static final class Keflex {
        byte[] genome;final KeflexBits cursor=new KeflexBits(0);
        Keflex(byte[] g){if(g.length==0)throw new IllegalArgumentException("empty genome");genome=g.clone();}
        long next(int k){return cursor.next(genome,k);}
        double random(){return next(53)*0x1.0p-53;}
        void ingest(byte[] other){genome=KeflexBits.ingest(genome,other,(int)cursor.pointer());}
    }
    /** Resolve an existing project virtual environment; never install or use PATH Python. */
    static Path detectPython(Path root,String override)throws IOException{
        root=root.toAbsolutePath().normalize();
        if(!Files.isDirectory(root))throw new IOException("forbanTearny directory does not exist: "+root);
        if(!override.isBlank()){
            Path p=root.resolve(override).normalize();
            if(Files.isDirectory(p)){Path exe=venvPython(p);if(exe!=null)return exe;}
            else if(Files.isRegularFile(p)&&p.getParent()!=null&&p.getParent().getParent()!=null
                    &&Files.isRegularFile(p.getParent().getParent().resolve("pyvenv.cfg")))return p;
            throw new IOException("Select an existing virtualenv directory or its Python executable: "+p);
        }
        for(String name:List.of(".venv","venv","virtualenv","env",".env")){
            Path p=venvPython(root.resolve(name));if(p!=null)return p;
        }
        List<Path> found=new ArrayList<>();
        try(var children=Files.list(root)){
            for(Path child:children.filter(Files::isDirectory).sorted().toList()){
                Path p=venvPython(child);if(p!=null)found.add(p);
            }
        }
        if(found.size()==1)return found.get(0);
        if(found.size()>1)throw new IOException("Multiple virtualenvs found; select one in Backend settings: "+found);
        throw new IOException("No existing virtualenv found in "+root+"; select its Python in Backend settings. System Python will not be used.");
    }
    static Path venvPython(Path dir){
        if(!Files.isRegularFile(dir.resolve("pyvenv.cfg")))return null;
        for(String name:List.of("Scripts/python.exe","bin/python","bin/python3")){
            Path p=dir.resolve(name);if(Files.isRegularFile(p))return p.toAbsolutePath().normalize();
        }
        return null;
    }
    static final class Worker implements AutoCloseable {
        final String root,python;final Path executable;final Process process;final BufferedInputStream reader;final BufferedOutputStream writer;Boolean binary,linearExchange;
        final ExecutorService reads=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"keras-reply");t.setDaemon(true);return t;});
        Worker(String root,String python)throws IOException{
            this.root=root;this.python=python;
            Path dir=Path.of(root).toAbsolutePath().normalize(),script=dir.resolve("apps/ganglion/worker.py");
            if(!Files.isRegularFile(script))throw new IOException("Missing forbanTearny worker; pull repository");
            executable=detectPython(dir,python);
            ProcessBuilder pb=new ProcessBuilder(executable.toString(),"-u",script.toString()).directory(dir.toFile());
            pb.environment().remove("PYTHONHOME");
            pb.environment().remove("PYTHONPATH");
            pb.environment().put("VIRTUAL_ENV",executable.getParent().getParent().toString());
            String pathKey=pb.environment().keySet().stream().filter(k->k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
            pb.environment().put(pathKey,executable.getParent()+File.pathSeparator+pb.environment().getOrDefault(pathKey,""));
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            process=pb.start();reader=new BufferedInputStream(process.getInputStream(),65536);
            writer=new BufferedOutputStream(process.getOutputStream(),65536);
        }
        boolean alive(){return process.isAlive();}
        boolean binarySupported()throws Exception{
            if(binary==null){try{binary=request("CAPS").equals("binary-tensors-v1");}catch(IOException ex){if(!ex.getMessage().contains("unknown request"))throw ex;binary=false;}}
            return binary;
        }
        Tensor eval(Node n,float[] in,int[] shape)throws Exception{
            String dims=String.join(",",Arrays.stream(shape).mapToObj(Integer::toString).toList());
            if(binarySupported())return requestBinary("EVAL3\t"+n.id+"\t"+n.kind+"\t"+n.units+"\t"+n.activation+"\t"+dims,in);
            String reply;
            try{reply=request("EVAL2\t"+n.id+"\t"+n.kind+"\t"+n.units+"\t"+n.activation+"\t"+dims+"\t"+Base64.getEncoder().encodeToString(bytes(in)));}
            catch(IOException ex){throw new IOException(n.kind+" input "+Arrays.toString(shape)+": "+(ex.getMessage().contains("unknown request")?"Update forbanTearny and restart Ganglion (EVAL2 required)":ex.getMessage()),ex);}
            return parseTensor(reply);
        }
        Tensor trial(Node n,float[] input,int[] shape,int start,float[] delta)throws Exception{
            String dims=String.join(",",Arrays.stream(shape).mapToObj(Integer::toString).toList());
            if(binarySupported())return requestBinary("TRIAL3\t"+n.id+"\t"+start+"\t"+Base64.getEncoder().encodeToString(bytes(delta))+"\t"+dims,input);
            return parseTensor(request("TRIAL\t"+n.id+"\t"+start+"\t"+Base64.getEncoder().encodeToString(bytes(delta))+"\t"+dims+"\t"+Base64.getEncoder().encodeToString(bytes(input))));
        }
        Tensor parseTensor(String reply)throws IOException{
            String[] parts=reply.split("\t",2);if(parts.length!=2)throw new IOException("Invalid shaped tensor reply");
            int[] outShape=Arrays.stream(parts[0].split(",")).mapToInt(Integer::parseInt).toArray();
            float[] out=floats(Base64.getDecoder().decode(parts[1]));validateShape(outShape,out.length);
            return new Tensor(out,outShape);
        }
        long requestNanos;int requests;
        String request(String command)throws Exception{
            long start=System.nanoTime();requests++;try{return requestImpl(command);}finally{requestNanos+=System.nanoTime()-start;}
        }
        static String readLine(InputStream in)throws IOException{
            ByteArrayOutputStream out=new ByteArrayOutputStream(128);
            for(int b;(b=in.read())!=-1;){
                if(b=='\n')return out.toString(StandardCharsets.UTF_8);
                if(out.size()>=2*1024*1024)throw new IOException("Oversized worker reply");out.write(b);
            }
            return null;
        }
        static Tensor readBinary(InputStream reader)throws IOException{
            String header=readLine(reader);
            if(header==null)throw new EOFException("Worker exited");
            if(header.startsWith("ERR\t"))throw new IOException(header.substring(4));
            String[] parts=header.split("\t",-1);
            if(parts.length!=3||!parts[0].equals("OKB"))throw new EOFException("Invalid binary tensor header");
            try{
                int length=Integer.parseInt(parts[2]);if(length<4||length>1048576||length%4!=0)throw new EOFException("Invalid binary tensor length");
                byte[] data=reader.readNBytes(length);if(data.length!=length)throw new EOFException("Truncated binary tensor");
                int[] shape=Arrays.stream(parts[1].split(",")).mapToInt(Integer::parseInt).toArray();
                float[] out=floats(data);validateShape(shape,out.length);return new Tensor(out,shape);
            }catch(NumberFormatException ex){throw new EOFException("Invalid binary tensor metadata");}
        }
        Tensor requestBinary(String command,float[] input)throws Exception{
            long start=System.nanoTime();requests++;
            try{
                byte[] data=bytes(input);
                writer.write((command+"\t"+data.length+"\n").getBytes(StandardCharsets.UTF_8));writer.write(data);writer.flush();
                Future<Tensor> future=reads.submit(()->readBinary(reader));
                try{return future.get(90,TimeUnit.SECONDS);}
                catch(ExecutionException ex){
                    if(ex.getCause() instanceof EOFException){close();throw new IOException("Binary worker stream stopped",ex.getCause());}
                    if(ex.getCause() instanceof IOException io)throw io;
                    close();throw new IOException("Invalid binary worker response",ex.getCause());
                }
                catch(Exception ex){future.cancel(true);close();throw new IOException("Keras worker timed out or stopped",ex);}
            }finally{requestNanos+=System.nanoTime()-start;}
        }
        String requestImpl(String command)throws Exception{
            writer.write((command+"\n").getBytes(StandardCharsets.UTF_8));writer.flush();
            Future<String> future=reads.submit(()->readLine(reader));String reply;
            try{reply=future.get(90,TimeUnit.SECONDS);}catch(Exception e){future.cancel(true);close();throw new IOException("Keras worker timed out or stopped",e);}
            if(reply==null){close();throw new IOException("Keras worker exited");}
            if(reply.startsWith("ERR\t"))throw new IOException(reply.substring(4));
            if(!reply.startsWith("OK\t")){close();throw new IOException("Invalid Keras response");}
            return reply.substring(3);
        }
        public void close(){process.destroyForcibly();reads.shutdownNow();}
    }
    static final class Mic {
        final String device;final SampleStream samples=new SampleStream(48000*6);volatile String failure;volatile TargetDataLine line;volatile boolean active;int generation;
        Mic(String device){this.device=device;}
        synchronized void start(){if(active)return;active=true;failure=null;int g=++generation;Thread t=new Thread(()->capture(g),"mic-capture");t.setDaemon(true);t.start();}
        void capture(int g){
            TargetDataLine local=null;
            try{
                local=Microphones.open(device);AudioFormat f=local.getFormat();int channels=f.getChannels(),stride=channels*2;
                Microphones.Resampler resampler=new Microphones.Resampler(f.getSampleRate());
                synchronized(this){if(g!=generation)return;line=local;samples.clear();}
                local.start();byte[] b=new byte[2048*channels];
                while(active){
                    int n=local.read(b,0,b.length);if(n<=0)throw new IOException("Capture stream stopped");
                    synchronized(this){
                        if(g!=generation)break;
                        for(int i=0;i+stride<=n;i+=stride)resampler.accept(Pcm16.mono(b,i,channels),samples::append);
                    }
                }
            }catch(Exception ex){synchronized(this){if(g==generation)failure="Microphone "+Microphones.label(device)+": "+ex.getMessage();}}
            finally{if(local!=null)local.close();synchronized(this){if(g==generation)line=null;}}
        }
        synchronized void stop(){if(!active)return;active=false;generation++;TargetDataLine l=line;line=null;if(l!=null){Thread t=new Thread(l::close,"mic-close");t.setDaemon(true);t.start();}}
    }
}
