import capabilities.NativeTones;
import java.util.*;

public final class NativeTonesTest {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    public static void main(String[] args){
        try(var oscillator=new NativeTones.Oscillator()){
            oscillator.render(223,317,.5,.25,.051,false);
            int n=oscillator.rendered().frames();
            oscillator.render(223,317,.5,.25,.051,false);
            double expected=.25*Math.cos(Math.PI/4)*Math.sin(2*Math.PI*223*n/NativeTones.RATE);
            check(Math.abs(oscillator.rendered().samples()[0]-expected)<1e-6,"phase continuity");
            var loop=oscillator.render(223,317,.5,.25,.051,true);
            check(loop.get("phase").equals(List.of(0.,0.)),"loop resets phase");
        }
        var targets=Map.of("a",new NativeTones.Target(220,.25,.5));
        var a=NativeTones.mix(1024,targets,Map.of());var b=NativeTones.mix(1024,targets,a.next());
        check(a.audio().samples()[0]==0,"attack");
        double predicted=Math.sin(a.next().get("a").phase())*.5*Math.cos(.25*Math.PI/2);
        check(Math.abs(b.audio().samples()[0]-predicted)<1e-6,"mixer phase");
        var tail=NativeTones.mix(1024,Map.of(),b.next());
        check(tail.next().isEmpty(),"removed voice");
        check(tail.audio().samples()[2046]==0&&tail.audio().samples()[2047]==0,"release");
        try(var mixer=new NativeTones.Mixer()){
            mixer.replace(List.of(List.of("a",220,.5,.2)));
            check(mixer.step(50).containsKey("audio"),"offline block");
            try{mixer.replace(List.of(List.of("a",220,.5,.2),List.of("a",330,.5,.2)));throw new AssertionError("duplicate accepted");}catch(IllegalArgumentException expected){}
        }
        System.out.println("Native tone tests passed");
    }
}
