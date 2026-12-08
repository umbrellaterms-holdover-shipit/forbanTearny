package maritime;

import java.util.*;
public final class Texture06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args){
        String a="000000000000000000000000"+"0".repeat(40),b="00000000ffffffffffffffff"+"f".repeat(40);
        var low=Texture06.express(a);var high=Texture06.express(b);
        check(low.equals(Texture06.express(a)),"determinism");
        check(low.seed()==0&&high.seed()==65535,"seed range");
        check(Math.abs(low.frequency()-.8)<1e-6&&Math.abs(high.frequency()-8)<1e-6,"scale range");
        check(low.contrast()<high.contrast()&&low.grain()==-1&&high.grain()==1,"contrast and grain");
        check(Texture06.NONE.contrast()==0,"untextured surface");
        check(Texture06.coordinate(48,0)==Texture06.coordinate(0,-48),"adjacent regions share coordinates");
        check(Texture06.coordinate(4,1)==Texture06.coordinate(4-7,1-7),"assembly recenter invariance");
        check(Texture06.coordinate(4,1)==3,"local coordinate independent of world pose");
        System.out.println("Texture06 profile and coordinate checks passed.");
    }
}
