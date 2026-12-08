package capabilities;

import java.util.*;
import java.util.function.Function;

/** Explicit, circular byte-wise processors for the Atlas patch graph. */
public final class AtlasMix {
    private AtlasMix(){}
    public static final int MAX_OUTPUT=65536;
    public enum Mode { SINGLE, BLEND, ADD, SUBTRACT, MULTIPLY, XOR, AND, OR, INTERLEAVE, MASK }
    public static byte[] process(byte[] a,byte[] b,Mode mode,int count,double mix,double gain){
        if(a==null||a.length==0||mode==null||count<1||count>MAX_OUTPUT||!Double.isFinite(mix)||mix<0||mix>1||!Double.isFinite(gain)||gain<0||gain>4)
            throw new IllegalArgumentException("Invalid processor");
        if(mode!=Mode.SINGLE&&(b==null||b.length==0))throw new IllegalArgumentException("Missing second input");
        if(mode==Mode.SINGLE&&gain==1)return a;
        byte[] out=new byte[count];
        for(int i=0;i<count;i++){
            int x=a[i%a.length]&255,y=b==null?0:b[i%b.length]&255;
            double v=switch(mode){
                case SINGLE->x;case BLEND->x*(1-mix)+y*mix;case ADD->x+y*mix;
                case SUBTRACT->x-y*mix;case MULTIPLY->x*((1-mix)+mix*y/255.0);
                case XOR->x^y;case AND->x&y;case OR->x|y;
                case INTERLEAVE->(i&1)==0?a[(i/2)%a.length]&255:b[(i/2)%b.length]&255;
                case MASK->(y/255.0)>=mix?x:0;
            };
            out[i]=(byte)Math.max(0,Math.min(255,Math.round(v*gain)));
        }return out;
    }
    /** Whether a proposed immediate dependency can already reach its consumer. */
    public static <T> boolean reaches(T start,T target,Function<T,List<T>> dependencies){
        if(start==null)return false;
        Set<T> seen=new HashSet<>();ArrayDeque<T> queue=new ArrayDeque<>();queue.add(start);
        while(!queue.isEmpty()){
            T p=queue.removeFirst();if(p==target||p.equals(target))return true;
            if(seen.add(p))for(T q:dependencies.apply(p))if(q!=null)queue.addLast(q);
        }return false;
    }
}
