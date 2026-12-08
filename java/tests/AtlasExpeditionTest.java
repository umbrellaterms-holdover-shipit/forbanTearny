import capabilities.AtlasExpedition;
import java.util.Arrays;
public final class AtlasExpeditionTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        byte[] source={0,1,2,3};
        var a=AtlasExpedition.sample(source,3,false,42);
        check(a.size()==6&&a.get(0).sourceOffset()==3&&Arrays.equals(a.get(0).bytes(),new byte[]{3,0,1,2}));
        check(a.get(0).distinct()==4&&Math.abs(a.get(0).entropy()-2)<1e-12);
        var b=AtlasExpedition.sample(source,3,true,42);var c=AtlasExpedition.sample(source,3,true,42);
        for(int i=0;i<b.size();i++){var d=b.get(i);check(Arrays.equals(d.bytes(),c.get(i).bytes()));
            byte[] expected=capabilities.AtlasVariants.region(source,d.sourceOffset(),AtlasExpedition.REGION);
            if(d.changedBit()>=0)expected[d.changedBit()/8]^=(byte)(1<<(d.changedBit()%8));
            check(Arrays.equals(d.bytes(),expected));
        }
        byte[] copy=b.get(0).bytes();copy[0]=99;check(b.get(0).bytes()[0]==3&&source[0]==0);
        var large=AtlasExpedition.sample(new byte[10000],9999,false,7);check(large.get(0).bytes().length==AtlasExpedition.REGION);
        System.out.println("AtlasExpeditionTest passed");
    }
}
