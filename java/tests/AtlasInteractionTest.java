import capabilities.AtlasFeedback;
import capabilities.AtlasDrawing;
import java.util.*;
public final class AtlasInteractionTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        Map<Integer,byte[]> old=new HashMap<>();old.put(1,new byte[]{1});old.put(2,new byte[]{2});old.put(3,new byte[]{3});
        List<Integer> failures=new ArrayList<>();
        var next=AtlasFeedback.capture(List.of(1,2,3),i->{if(i==3)throw new IllegalArgumentException();return old.get(3-i);},(i,e)->failures.add(i));
        check(old.get(1)[0]==1&&old.get(2)[0]==2&&failures.equals(List.of(3)));
        old.putAll(next);check(old.get(1)[0]==2&&old.get(2)[0]==1&&old.get(3)[0]==3);
        double[] line=new double[5];AtlasDrawing.stroke(line,4,4,0,0);check(Arrays.equals(line,new double[]{0,1,2,3,4}));
        double[] grid=new double[9];AtlasDrawing.grid(grid,3,0,8,1);check(Arrays.equals(grid,new double[]{1,0,0,0,1,0,0,0,1}));
        check(AtlasDrawing.value(-Double.MAX_VALUE,Double.MAX_VALUE,.5)==0);
        System.out.println("AtlasInteractionTest passed");
    }
}
