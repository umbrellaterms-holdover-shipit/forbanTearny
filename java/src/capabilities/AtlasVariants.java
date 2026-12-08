package capabilities;

import java.util.Arrays;
import java.util.Random;

public final class AtlasVariants {
    private AtlasVariants(){}
    public static byte[] region(byte[] material,int offset,int cap){
        if(material==null||material.length==0||offset<0||offset>=material.length||cap<1)throw new IllegalArgumentException("Invalid material region");
        int n=Math.min(material.length,cap);byte[] bytes=new byte[n];
        int first=Math.min(n,material.length-offset);
        System.arraycopy(material,offset,bytes,0,first);
        if(first<n)System.arraycopy(material,0,bytes,first,n-first);
        return bytes;
    }
    public static byte[] mutate(byte[] material,int expressed,Random random){
        if(material==null||material.length==0||random==null)throw new IllegalArgumentException("Invalid mutation");
        byte[] out=material.clone();int n=Math.max(1,Math.min(out.length,expressed));
        int flips=1+random.nextInt(Math.min(4,n));
        for(int i=0;i<flips;i++)out[random.nextInt(n)]^=(byte)(1<<random.nextInt(8));
        if(Arrays.equals(out,material))out[0]^=1;
        return out;
    }
}
