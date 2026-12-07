package capabilities;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class SharedGeneticsTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static int at(byte[] bytes,long i){return i<0||i>=bytes.length?0:bytes[(int)i]&255;}
    static int reference(int a,int b,int m){
        int result=0;for(int k=0;k<8;k++)result|=(((m&(1<<k))!=0?a:b)&(1<<k));return result;
    }
    static byte[] expected(byte[] a,byte[] b,byte[] mask,long offset){
        byte[] result=new byte[Math.max(a.length,b.length)];
        long p=mask.length==0?0:Math.floorMod(offset,mask.length);
        for(int i=0;i<result.length;i++){
            result[i]=(byte)reference(at(a,i),at(b,i),at(mask,p));
            if(mask.length>0&&++p==mask.length)p=0;
        }return result;
    }
    public static void main(String[] args)throws Exception{
        for(int a=0;a<256;a++)for(int b=0;b<256;b++)for(int m=0;m<256;m++)
            check(GenomeMaskBlend.combine(a,b,m)==reference(a,b,m),"byte mask");
        Random rng=new Random(7712);
        for(int a=0;a<13;a++)for(int b=0;b<13;b++)for(int m=0;m<8;m++){
            byte[] av=new byte[a],bv=new byte[b],soil=new byte[m];rng.nextBytes(av);rng.nextBytes(bv);rng.nextBytes(soil);
            for(long offset:new long[]{0,1,-1,Long.MAX_VALUE,Long.MIN_VALUE}){
                byte[] old=expected(av,bv,soil,offset);
                var out=new ByteArrayOutputStream();
                long end=GenomeMaskBlend.stream(old.length,m,offset,i->at(av,i),i->at(bv,i),i->at(soil,i),out);
                int last=old.length;while(last>0&&old[last-1]==0)last--;
                check(Arrays.equals(old,out.toByteArray())&&end==last,"stream crossover and trim offset");
                if(m>0&&offset==0)check(Arrays.equals(old,GenomeMaskBlend.blend(av,bv,soil)),"cyclic array");
            }
        }
        byte[] a={(byte)0xf0,0},b={15,0},soil={(byte)0xaa};
        var out=new ByteArrayOutputStream();
        check(GenomeMaskBlend.stream(2,1,0,i->at(a,i),i->at(b,i),i->at(soil,i),out)==1&&Arrays.equals(out.toByteArray(),new byte[]{(byte)0xa5,0}),"Maritime trim contract");
        Path dir=Files.createTempDirectory("genetic-sharing-");
        try{
            Path pa=dir.resolve("a.bin"),pb=dir.resolve("b.bin"),pm=dir.resolve("mask.bin");
            Files.write(pa,new byte[]{(byte)255,42});Files.write(pb,new byte[]{3,7,9});Files.write(pm,new byte[]{(byte)255});
            var g=new NativeGenetics();g.load("a",pa);g.load("b",pb);g.load("mask",pm);g.breed("file",8,50);
            Path child=dir.resolve("child.bin");g.save(child);
            check(Arrays.equals(Files.readAllBytes(child),new byte[]{(byte)255,7,9}),"actual NativeGenetics zero-padded mask");
            var left=new FilePond.Genome("left",null,2,0,new byte[]{1,2});
            var right=new FilePond.Genome("right",null,3,0,new byte[]{3,4,5});
            var random=new Random(77);byte[] expected=new byte[3];
            for(int i=0;i<3;i++)expected[i]=(byte)reference(at(left.bytes(),i),at(right.bytes(),i),random.nextInt(256));
            check(Arrays.equals(FilePond.Genome.cross(left,right,new Random(77)).bytes(),expected),"actual FilePond seed replay");
            check(Arrays.equals(left.ingest(new byte[]{4,5,6},1).bytes(),new byte[]{4,4,4}),"actual FilePond ingest");
        }finally{try(var files=Files.walk(dir)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("SharedGeneticsTest passed");
    }
}
