package ganglion;

import java.util.*;

/** One paced output stream per selected device, even when multiple mixers share it. */
final class MixerOutputs implements AutoCloseable {
    record Route(String device,List<String> nodes){}
    static List<Route> routes(List<Engine.Node> graph){
        Map<String,List<String>> byDevice=new LinkedHashMap<>();
        for(var n:graph)if(n.kind().equals("Mixer")&&!GraphReward.mixer(n)&&!n.file().isBlank())
            byDevice.computeIfAbsent(n.file(),k->new ArrayList<>()).add(n.id());
        return byDevice.entrySet().stream().map(e->new Route(e.getKey(),List.copyOf(e.getValue()))).toList();
    }
    static final class Sink{
        final AudioOutput output=new AudioOutput();
        final ActivityMixer mix=new ActivityMixer();
        final String device;
        Sink(String device){this.device=device;output.listen("route",false,device);}
    }
    private final Map<String,Sink> sinks=new LinkedHashMap<>();
    private List<Route> active=List.of();
    synchronized void sync(List<Engine.Node> graph){
        active=routes(graph);
        Set<String> needed=new HashSet<>();for(Route route:active)needed.add(route.device());
        for(String id:new ArrayList<>(sinks.keySet()))if(!needed.contains(id)){sinks.remove(id).output.close();}
        for(Route route:active)sinks.computeIfAbsent(route.device(),Sink::new);
    }
    synchronized boolean ready(int frames){
        boolean ready=true;
        for(Sink sink:sinks.values())if(!sink.output.ready(frames))ready=false;
        return ready;
    }
    synchronized void accept(Map<String,float[]> values,Map<String,int[]> shapes,Map<String,SampleStream.Stamp> stamps,int frames){
        for(Route route:active){
            Sink sink=sinks.get(route.device());
            if(sink==null||sink.output.listening==null)continue;
            ActivityMixer.Block block=sink.mix.begin(frames);
            boolean valid=false;
            for(String id:route.nodes()){
                float[] signal=values.get(id);int[] shape=shapes.get(id);SampleStream.Stamp stamp=stamps.get(id);
                if(signal!=null&&shape!=null&&shape.length==1&&signal.length==frames&&stamp!=null&&stamp.frames()==frames){
                    block.add(id,signal);valid=true;
                }else block.add(id,null);
            }
            float[] mixed=block.finish();
            if(valid)sink.output.enqueue(AudioOutput.nativePcm(mixed));
        }
    }
    synchronized int pendingFrames(){return sinks.values().stream().mapToInt(s->s.output.pendingFrames()).max().orElse(0);}
    synchronized boolean paced(){return sinks.values().stream().anyMatch(s->s.output.paced);}
    synchronized String status(String device){
        if(device.isBlank())return "Output disabled";
        Sink sink=sinks.get(device);return sink==null?"Starts when graph runs":sink.output.status;
    }
    synchronized void retry(String device){
        Sink sink=sinks.remove(device);if(sink!=null)sink.output.close();
    }
    public synchronized void close(){for(Sink sink:sinks.values())sink.output.close();sinks.clear();active=List.of();}
}
