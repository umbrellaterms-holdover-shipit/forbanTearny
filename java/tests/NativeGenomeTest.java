import capabilities.*;
import java.util.*;
import java.nio.file.*;

public final class NativeGenomeTest {
    static void check(boolean b,String what){if(!b)throw new AssertionError(what);}
    public static void main(String[] args)throws Exception{
        NativeKeflex k=new NativeKeflex();
        k.install(new byte[]{1,(byte)130},"test",0);
        check(k.bits(12).intValue()==0x201,"little-endian 12 bits");
        check(k.bits(4).intValue()==8,"buffer");
        k.rewind();check(k.bits(16).intValue()==0x8201,"rewind");
        check(HexFormat.of().formatHex(NativeKeflex.strand("water")).equals("80049509000000000000008c057761746572942e"),"pickle4");
        for(byte[] genome:new byte[][]{{1},{1,2,3},NativeKeflex.SAMPLE}){
            for(int offset:new int[]{0,genome.length-1}){
                k.install(genome,"test",offset);k.ingest("waters");
                double[] v=NativeKeflex.vector(genome,"waters",128,offset);
                for(double d:v)check(d==k.random(),"window equivalence");
            }
        }
        k.sample(0);
        var result=NativeEmbeddings.map(k,"water\nfire\nwater",128,0,"euclidean");
        var rows=(List<?>)result.get("vectors");check(rows.get(0).equals(rows.get(2)),"duplicate vector");
        check(((Number)result.get("stress")).doubleValue()<1e-6,"MDS stress");
        var g=new NativeGenetics();g.breed("random",0,100);
        var info=g.info(0);check(info.get("a_bits").equals(info.get("total_bits")),"mask 100%");
        g.mutate(1,5);check(g.info(0).get("changed_bits").equals(1),"mutation");
        g.mutate(1,5);check(g.info(0).get("changed_bits").equals(0),"mutation reversal");
        System.out.println("Native genome regression passed");
    }
}
