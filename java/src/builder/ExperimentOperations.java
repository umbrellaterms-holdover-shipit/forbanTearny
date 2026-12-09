package builder;

import capabilities.*;
import java.util.*;

/** Actual native calls used by the isolated experiment harness. State is per child instance. */
public final class ExperimentOperations {
    private final NativeKeflex keflex=new NativeKeflex();
    private Map<String,NativeTones.Voice> voices=Map.of();
    private final float[] history=new float[2];
    public Object invoke(String id,List<String> args){
        var recipe=ExperimentCatalog.get(id);
        if(args.size()!=recipe.fields().size())throw new IllegalArgumentException("Wrong argument count");
        return switch(id){
            case "keflex" -> {
                String text=boundedText(args.get(0),1024);int count=integer(args.get(1),1,64);
                keflex.ingest(text);yield draw(count);
            }
            case "keflex_draw" -> draw(integer(args.get(0),1,64));
            case "tone" -> {
                double hz=number(args.get(0),20,12000),pan=number(args.get(1),0,1),amp=number(args.get(2),0,1);
                int frames=integer(args.get(3),64,4096);
                var block=NativeTones.mix(frames,Map.of("voice",new NativeTones.Target(hz,pan,amp)),voices);
                voices=block.next();
                var clip=block.audio();ArrayList<Double> values=new ArrayList<>();
                int count=Math.min(128,frames);
                for(int i=0;i<count;i++)values.add((double)clip.samples()[(i*(frames-1)/Math.max(1,count-1))*2]);
                yield Map.of("frames",frames,"rate",clip.rate(),"channels",clip.channels(),"rms",CapabilityRegistry.rms(clip),"phase",voices.get("voice").phase(),"samples",values);
            }
            case "pitch" -> {
                double hz=number(args.get(0),65,1500);int frames=integer(args.get(1),256,4096);
                var block=NativeTones.mix(frames,Map.of("voice",new NativeTones.Target(hz,.5,.8)),Map.of());
                var clip=block.audio();double[] mono=new double[frames];
                for(int i=0;i<frames;i++)mono[i]=(clip.samples()[i*2]+(double)clip.samples()[i*2+1])*.5;
                var pitch=NativeSignal.pitch(mono,clip.rate());Map<String,Object> out=new LinkedHashMap<>();
                out.put("expected_hz",hz);out.put("detected_hz",pitch.hz());out.put("confidence",pitch.confidence());yield out;
            }
            case "convolve" -> Map.of("values",boxed(NativeFft.convolve(array(args.get(0),1,64),array(args.get(1),1,64))));
            case "dense" -> {
                float[] input=floats(array(args.get(0),2,2)),weights=floats(array(args.get(1),6,6)),out=new float[2];
                NeuralKernels.centered(input,1,2,2,1,weights,0,out);yield Map.of("values",boxed(out));
            }
            case "causal" -> {
                float[] input={(float)number(args.get(0),-10000,10000)},weights=floats(array(args.get(1),4,4)),out=new float[1];
                NeuralKernels.causal(input,1,1,3,history,weights,0,out);
                NeuralKernels.advanceHistory(input,1,history);yield Map.of("values",boxed(out),"history",boxed(history));
            }
            case "tokens" -> {
                String text=boundedText(args.get(0),256);List<Object> positions=new ArrayList<>();
                TextTokens.positioned(text,(term,start,end)->positions.add(List.of(term,start,end)));
                yield Map.of("folded",TextTokens.folded(text),"positioned",positions);
            }
            case "pan" -> {
                double gain=number(args.get(0),0,4),pan=number(args.get(1),-1,1);
                yield Map.of("values",List.of(AudioMath.powerLeft(gain,pan),AudioMath.powerRight(gain,pan)));
            }
            default -> throw new IllegalArgumentException("Unknown experiment");
        };
    }
    private Object draw(int count){
        Map<String,Object> result=keflex.draw(count);
        return Map.of("values",result.get("values"),"state",result.get("state"));
    }
    static String boundedText(String value,int limit){if(value.length()>limit)throw new IllegalArgumentException("Text too long");return value;}
    static double number(String s,double lo,double hi){
        double v=Double.parseDouble(s.trim());if(!Double.isFinite(v)||v<lo||v>hi)throw new IllegalArgumentException("Expected number "+lo+" to "+hi);return v;
    }
    static int integer(String s,int lo,int hi){int n=Integer.parseInt(s.trim());if(n<lo||n>hi)throw new IllegalArgumentException("Expected integer "+lo+" to "+hi);return n;}
    static double[] array(String text,int lo,int hi){
        String[] tokens=text.split(",",-1);if(tokens.length<lo||tokens.length>hi)throw new IllegalArgumentException("Expected "+lo+"–"+hi+" values");
        double[] out=new double[tokens.length];for(int i=0;i<out.length;i++)out[i]=number(tokens[i],-10000,10000);return out;
    }
    static float[] floats(double[] v){float[] out=new float[v.length];for(int i=0;i<v.length;i++)out[i]=(float)v[i];return out;}
    static List<Double> boxed(double[] v){return Arrays.stream(v).boxed().toList();}
    static List<Double> boxed(float[] v){ArrayList<Double> out=new ArrayList<>();for(float n:v)out.add((double)n);return out;}
}
