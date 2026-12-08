package capabilities;

import java.util.*;

/** An expedition samples bounded, reproducible regions of explicitly supplied
 * material. Descriptions are observations, not an aesthetic ranking. */
public final class AtlasExpedition {
    private AtlasExpedition(){}
    public static final int REGION=768, CARDS=6;
    public record Discovery(byte[] bytes,int sourceOffset,int distinct,double entropy,int changedBit){
        public Discovery{bytes=bytes.clone();}
        @Override public byte[] bytes(){return bytes.clone();}
    }
    public static List<Discovery> sample(byte[] source,int start,boolean mutations,long seed){
        if(source==null||source.length==0||start<0||start>=source.length)throw new IllegalArgumentException("Source");
        var rng=new Random(seed);var result=new ArrayList<Discovery>();
        // Include the current region, then visit other offsets; if the material
        // is short, optional one-bit changes give the gallery new neighbors.
        Set<Integer> used=new HashSet<>();
        for(int k=0;k<CARDS;k++){
            int at=k==0?start:rng.nextInt(source.length);
            for(int tries=0;tries<24&&used.contains(at)&&used.size()<source.length;tries++)at=rng.nextInt(source.length);
            used.add(at);
            byte[] b=AtlasVariants.region(source,at,REGION);
            int bit=-1;
            if(mutations&&k>0&&(k%2==1||source.length<CARDS)){bit=rng.nextInt(b.length*8);b[bit/8]^=(byte)(1<<(bit%8));}
            int[] histogram=new int[256];for(byte v:b)histogram[v&255]++;
            int distinct=0;double entropy=0;
            for(int n:histogram)if(n>0){distinct++;double p=n/(double)b.length;entropy-=p*Math.log(p)/Math.log(2);}
            result.add(new Discovery(b,at,distinct,entropy,bit));
        }
        return List.copyOf(result);
    }
}
