import capabilities.AtlasMix;
import java.util.*;
public final class AtlasMixTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        byte[] a={0,100,(byte)255},b={(byte)200,50};
        check(Arrays.equals(AtlasMix.process(a,b,AtlasMix.Mode.BLEND,4,.5,1),new byte[]{100,75,(byte)228,25}));
        check(Arrays.equals(AtlasMix.process(a,b,AtlasMix.Mode.ADD,3,1,1),new byte[]{(byte)200,(byte)150,(byte)255}));
        check(Arrays.equals(AtlasMix.process(a,b,AtlasMix.Mode.MASK,3,.5,1),new byte[]{0,0,(byte)255}));
        check(Arrays.equals(AtlasMix.process(a,b,AtlasMix.Mode.INTERLEAVE,6,.5,1),new byte[]{0,(byte)200,100,50,(byte)255,(byte)200}));
        check(Arrays.equals(AtlasMix.process(a,null,AtlasMix.Mode.SINGLE,3,0,2),new byte[]{0,(byte)200,(byte)255}));
        Map<Integer,List<Integer>> edges=Map.of(1,List.of(2,3),2,List.of(4),3,List.of(),4,List.of(1));
        check(AtlasMix.reaches(1,4,i->edges.getOrDefault(i,List.of())));
        check(!AtlasMix.reaches(1,5,i->edges.getOrDefault(i,List.of())));
        System.out.println("AtlasMixTest passed");
    }
}
