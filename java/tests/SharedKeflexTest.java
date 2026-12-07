package capabilities;

import java.math.BigInteger;
import java.nio.file.*;
import java.io.*;
import java.util.*;

public final class SharedKeflexTest {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static long reference(byte[] data,long offset,int width){
        long v=0;for(int i=0;i<width;i++){long bit=offset+i;v|=(long)((data[(int)((bit/8)%data.length)]>>>(bit%8))&1)<<i;}return v;
    }
    public static void main(String[] args)throws Exception{
        Random random=new Random(1234);
        for(int size=1;size<=32;size++){
            byte[] genome=new byte[size];random.nextBytes(genome);
            for(int offset=0;offset<size;offset++){
                var core=new KeflexBits(offset);
                var anatomy=new FileCreature.Bits(genome,offset);
                var nativeWide=new NativeKeflex();nativeWide.install(genome,"fixture",offset);
                long bit=offset*8L;
                for(int i=0;i<108;i++){
                    int width=1+i%53;long expected=reference(genome,bit,width);
                    var saved=core.state();
                    check(core.next(genome,width)==expected,"core vector");
                    check(anatomy.next(width)==expected,"real anatomy consumer");
                    check(nativeWide.bits(width).equals(BigInteger.valueOf(expected)),"wide reader reference");
                    core.restore(saved);
                    check(core.next(genome,width)==expected,"restore");
                    check(core.pointer()==anatomy.pointer(),"cursor parity");bit+=width;
                }
            }
        }
        for(int a=0;a<=19;a++)for(int b=0;b<=24;b++){
            byte[] first=new byte[a],other=new byte[b];random.nextBytes(first);random.nextBytes(other);
            for(int offset=0;offset<Math.max(1,a);offset++){
                byte[] expected=new byte[Math.max(a,b)];
                for(int i=0;i<a;i++)expected[(i+offset)%expected.length]=first[i];
                for(int i=0;i<b;i++)expected[i]^=other[i];
                check(Arrays.equals(KeflexBits.ingest(first,other,offset),expected),"rotated XOR");
            }
        }
        byte[] g={1,2,3};var wide=new NativeKeflex();wide.install(g,"fixture",1);
        wide.bits(3);var before=wide.info();byte[] strand=NativeKeflex.strand("水");
        int pointer=((Number)before.get("next_byte")).intValue();
        byte[] expected=KeflexBits.ingest(g,strand,pointer);
        var after=wide.ingest("水");
        check(after.get("sha256").equals(NativeKeflex.hash(expected))&&after.get("bit_buffer").equals(before.get("bit_buffer"))&&after.get("buffered_bits").equals(before.get("buffered_bits")),"native text ingestion preserves pending bits");
        check(wide.bits(256).bitLength()<=256,"wide path retained");
        var empty=new KeflexBits(0);check(empty.next(0,p->0,53)==0&&empty.pointer()==0,"empty material");
        long size=(1L<<33)+3;var longCursor=new KeflexBits(size-1);
        check(longCursor.next(size,p->p==size-1?0xab:p==0?0xcd:0,16)==0xcdab&&longCursor.pointer()==1,"64-bit file offset wrap");
        Path path=Files.createTempFile("keflex-stream-",".bin");
        try{
            byte[] file={0x23,0x45,0x67};Files.write(path,file);
            try(var in=new RandomAccessFile(path.toFile(),"r")){
                var streamed=new KeflexBits(2);var memory=new KeflexBits(2);
                for(int n=1;n<=53;n++)check(streamed.next(in.length(),p->{in.seek(p);return in.readUnsignedByte();},n)==memory.next(file,n),"streaming file parity");
            }
        }finally{Files.deleteIfExists(path);}
        System.out.println("SharedKeflexTest passed");
    }
}
