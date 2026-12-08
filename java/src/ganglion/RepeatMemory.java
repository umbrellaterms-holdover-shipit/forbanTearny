package ganglion;

import java.util.*;

/** Records one mono clip, then emits exactly N copies before recording again. */
final class RepeatMemory {
    static final int MAX_MS=10000,MAX_REPEATS=100;
    static final long BUDGET=5L*1024*1024*1024;
    record Config(int millis,int repeats){
        Config{if(millis<1||millis>MAX_MS||repeats<1||repeats>MAX_REPEATS)throw new IllegalArgumentException("Invalid Repeat settings");}
        int samples(){return Math.max(1,SampleStream.RATE*millis/1000);}
        String encode(){return "repeat:"+millis+":"+repeats;}
        static Config parse(String s){
            if(s==null||s.isBlank())return new Config(1000,3);
            String[] p=s.split(":",-1);
            if(p.length!=3||!p[0].equals("repeat"))throw new IllegalArgumentException("Invalid Repeat settings");
            return new Config(Integer.parseInt(p[1]),Integer.parseInt(p[2]));
        }
    }
    static Config random(Random r){return new Config(250+r.nextInt(9751),2+r.nextInt(5));}
    static Engine.Node configure(Engine.Node n,Config c){return n.config(n.units(),n.activation(),c.encode(),n.ingest());}
    static final class State{
        final Config config;final String source;final float[] clip;
        int captured,position,played;
        State(Config config,String source){this.config=config;this.source=source;clip=new float[config.samples()];}
        boolean recording(){return captured<clip.length;}
        boolean needsInput(int frames){return recording()||(long)(config.repeats()-played)*clip.length-position<frames;}
        float[] process(float[] input,int frames){
            if(input!=null&&input.length!=frames)throw new IllegalArgumentException("Repeat input block length mismatch");
            float[] out=new float[frames];int at=0;
            while(at<frames){
                if(recording()){
                    if(input==null)break;
                    int count=Math.min(frames-at,clip.length-captured);
                    System.arraycopy(input,at,clip,captured,count);
                    captured+=count;at+=count;
                }else{
                    int count=Math.min(frames-at,clip.length-position);
                    System.arraycopy(clip,position,out,at,count);at+=count;position+=count;
                    if(position==clip.length){
                        position=0;
                        if(++played==config.repeats()){captured=0;played=0;}
                    }
                }
            }
            return out;
        }
        String status(){
            return recording()?String.format(Locale.ROOT,"Recording %.2f / %.2f s",captured/(double)SampleStream.RATE,config.millis()/1000.0):
                String.format(Locale.ROOT,"Playing %d / %d · %.2f s",played+1,config.repeats(),position/(double)SampleStream.RATE);
        }
    }
    final Map<String,State> states=new HashMap<>();
    void prepare(List<Engine.Node> nodes){
        Map<String,Engine.Node> index=GraphFixer.index(nodes);
        states.entrySet().removeIf(entry->{Engine.Node n=index.get(entry.getKey());State s=entry.getValue();return n==null||!n.kind().equals("Repeat")||!Objects.equals(n.input(),s.source)||!Config.parse(n.file()).equals(s.config);});
    }
    State state(Engine.Node n)throws java.io.IOException{
        Config c=Config.parse(n.file());State old=states.get(n.id());
        if(old!=null&&old.config.equals(c)&&Objects.equals(old.source,n.input()))return old;
        states.remove(n.id());
        long bytes=states.values().stream().mapToLong(s->4L*s.clip.length).sum();
        if(bytes+4L*c.samples()>BUDGET)throw new java.io.IOException("Repeat clip memory budget exceeded (5 GiB)");
        State next=new State(c,n.input());states.put(n.id(),next);return next;
    }
    void clear(){states.clear();}
}
