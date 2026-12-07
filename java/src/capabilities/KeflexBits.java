package capabilities;

/** Circular low-endian bit consumption shared by live graphs, anatomy and
 * file-backed materials. The caller owns material storage and ingestion policy. */
public final class KeflexBits {
    @FunctionalInterface public interface ByteReader<E extends Exception> {
        int at(long index)throws E;
    }
    public record State(long pointer,long buffer,int bits){}
    private long pointer,buffer;
    private int bits;
    public KeflexBits(long pointer){this.pointer=pointer;}
    public long pointer(){return pointer;}
    public State state(){return new State(pointer,buffer,bits);}
    /** State validity relative to a particular genome belongs to its owner. */
    public void restore(State state){pointer=state.pointer();buffer=state.buffer();bits=state.bits();}
    public long next(byte[] genome,int count){
        return next(genome.length,p->genome.length==0?0:genome[(int)p]&255,count);
    }
    /** Read at most eight bytes per draw. An empty file produces zeros without
     * advancing; the file reader supplies its existing bounds/IO semantics. */
    public <E extends Exception> long next(long size,ByteReader<E> reader,int count)throws E{
        if(count<1||count>53)throw new IllegalArgumentException("Bit width must be 1–53");
        while(bits<count){
            buffer|=(long)reader.at(pointer)<<bits;
            bits+=8;
            if(size>0&&++pointer==size)pointer=0;
        }
        long value=buffer&((1L<<count)-1);
        buffer>>>=count;bits-=count;
        return value;
    }
    /** Zero-pad to the larger length, rotate the first material right and XOR.
     * Does not alter either input or consume the caller's buffered bits. */
    public static byte[] ingest(byte[] first,byte[] other,int rotation){
        int n=Math.max(first.length,other.length);
        byte[] out=new byte[n];
        if(n==0)return out;
        int r=Math.floorMod(rotation,n),part=Math.min(first.length,n-r);
        System.arraycopy(first,0,out,r,part);
        if(part<first.length)System.arraycopy(first,part,out,0,first.length-part);
        for(int i=0;i<other.length;i++)out[i]^=other[i];
        return out;
    }
}
