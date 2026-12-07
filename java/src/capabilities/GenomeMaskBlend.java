package capabilities;

import java.io.IOException;
import java.io.OutputStream;
import java.util.function.IntUnaryOperator;

/** Shared bit-mask arithmetic. Length, mask policy, randomness and trimming
 * belong to the caller; none of these operations modifies the parent bytes. */
public final class GenomeMaskBlend {
    private GenomeMaskBlend(){}
    public static int combine(int a,int b,int mask){
        return ((a&mask)|(b&~mask))&255;
    }
    public static byte[] blend(byte[] a,byte[] b,byte[] mask){
        if(a==null)a=new byte[0];
        if(b==null)b=new byte[0];
        if(mask==null||mask.length==0)throw new IllegalArgumentException("mask must be non-null and non-empty");
        return blendGenerated(a,b,i->mask[i%mask.length]&255);
    }
    /** One mask draw per output byte, in order, including zero-padded bytes. */
    public static byte[] blendGenerated(byte[] a,byte[] b,IntUnaryOperator masks){
        byte[] result=new byte[Math.max(a.length,b.length)];
        for(int i=0;i<result.length;i++){
            int mask=masks.applyAsInt(i);
            result[i]=(byte)combine(i<a.length?a[i]&255:0,i<b.length?b[i]&255:0,mask);
        }
        return result;
    }
    /** Stream cyclic-soil crossover without whole-genome allocation. Readers
     * supply zero for missing bytes. Empty soil selects the second parent.
     * Return the last nonzero end offset; caller decides whether to trim. */
    public static long stream(long length,long soilLength,long offset,
            KeflexBits.ByteReader<IOException> a,KeflexBits.ByteReader<IOException> b,
            KeflexBits.ByteReader<IOException> soil,OutputStream out)throws IOException{
        if(length<0||soilLength<0)throw new IllegalArgumentException("Negative genome length");
        long p=soilLength==0?0:Math.floorMod(offset,soilLength),last=0;
        for(long i=0;i<length;i++){
            int mask=soil.at(p),v=combine(a.at(i),b.at(i),mask);
            if(v!=0)last=i+1;
            out.write(v);
            if(soilLength>0&&++p==soilLength)p=0;
        }
        return last;
    }
}
