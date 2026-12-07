import java.util.*;
public final class SharedWindTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args){
        String hash="0123456789abcdef".repeat(4);
        var profile=Wind05.profile(hash);
        var mix=new Wind05.Mixer();var reference=new Wind05.Channel(new Wind05.Voice(hash,profile,.15,-.4));
        for(double pan:new double[]{-.4,1,-1,0}){
            mix.targets(List.of(new Wind05.Voice(hash,profile,.15,pan)));
            reference.targetL=.15*Math.sqrt((1-pan)/2);reference.targetR=.15*Math.sqrt((1+pan)/2);
            byte[] actual=new byte[2048],expected=new byte[2048];
            mix.render(actual);
            for(int i=0;i<expected.length;i+=4){
                float x=reference.sample();double l=x*reference.left,r=x*reference.right;
                int a=(int)(32767*l/(1+Math.abs(l))),b=(int)(32767*r/(1+Math.abs(r)));
                expected[i]=(byte)a;expected[i+1]=(byte)(a>>8);expected[i+2]=(byte)b;expected[i+3]=(byte)(b>>8);
            }
            check(Arrays.equals(actual,expected),"wind block exact replay");
        }
        System.out.println("SharedWindTest passed");
    }
}
