import capabilities.AtlasVariants;
import java.util.*;
public final class AtlasVariantsTest {
    public static void main(String[] args){
        byte[] a={0,1,2,3,4};
        if(!Arrays.equals(AtlasVariants.region(a,3,4),new byte[]{3,4,0,1}))throw new AssertionError("wrap");
        if(!Arrays.equals(AtlasVariants.region(a,3,10),new byte[]{3,4,0,1,2}))throw new AssertionError("short region");
        for(int seed=0;seed<100;seed++){
            byte[] b=AtlasVariants.mutate(a,2,new Random(seed));
            if(Arrays.equals(a,b)||b[2]!=2||b[3]!=3||b[4]!=4||!Arrays.equals(a,new byte[]{0,1,2,3,4}))throw new AssertionError("mutation");
        }
        System.out.println("AtlasVariantsTest passed");
    }
}
