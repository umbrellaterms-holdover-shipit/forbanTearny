package builder;

import java.util.*;

/** Lenses on one direct-call graph; not independent or invented executable connections. */
public final class WiringLayers {
    private WiringLayers(){}
    public enum Layer {
        ALL("All connections"),DATA("Numeric data"),AUDIO("PCM audio"),TIME("Clock and dispatch paths"),EVENT("Interaction descendants"),STATE("Stateful paths"),PRESENTATION("Presentation");
        private final String title;Layer(String title){this.title=title;}public String toString(){return title;}
    }
    public static Set<String> edges(BuilderProject p,Layer layer){
        Set<String> result=new LinkedHashSet<>();
        Set<String> reachable=new HashSet<>();
        if(layer==Layer.TIME||layer==Layer.EVENT){
            for(var n:p.nodes())if(layer==Layer.TIME?(n.kind()==BuilderProject.Kind.CLOCK||n.kind()==BuilderProject.Kind.DELAY||n.kind()==BuilderProject.Kind.WORKER||n.kind()==BuilderProject.Kind.GL_VIEWPORT):n.kind()==BuilderProject.Kind.BUTTON||n.kind()==BuilderProject.Kind.SLIDER)reachable.add(n.id());
            boolean changed=true;while(changed){changed=false;for(var w:p.wires())if(reachable.contains(w.from())&&reachable.add(w.to()))changed=true;}
        }
        for(var w:p.wires()){
            var from=p.node(w.from()).kind();var to=p.node(w.to()).kind();
            boolean match=switch(layer){
                case ALL->true;
                case DATA->from.output==BuilderProject.Type.NUMBER;
                case AUDIO->from.output==BuilderProject.Type.PCM;
                case TIME,EVENT->reachable.contains(w.from());
                case STATE->stateful(from)||stateful(to);
                case PRESENTATION->to.visible;
            };
            if(match)result.add(w.id());
        }
        return Set.copyOf(result);
    }
    static boolean stateful(BuilderProject.Kind kind){return switch(kind){case KEFLEX,OSCILLATOR,CLOCK,CUSTOM,DELAY,WORKER,GL_VIEWPORT->true;default->false;};}
}
