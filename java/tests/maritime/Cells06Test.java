package maritime;

import java.io.*;
import java.util.*;
public final class Cells06Test {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        var c=new Cells06(48,512,48);
        check(c.pageCount()==0&&c.get(c.length-1)==0,"empty sky and ocean allocate no pages");
        c.set(0,1);c.set(c.length-1,2);check(c.pageCount()==2&&c.highest(47,47)==511,"separate vertical pages");
        c.set(c.length-1,0);check(c.pageCount()==1&&c.highest(47,47)==-1,"empty page reclaimed");
        for(int y=16;y<32;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)c.set((y*48+z)*48+x,3);
        var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){c.write(out);}
        check(bytes.size()<100,"uniform strata compressed");
        var r=Cells06.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),48,512,48,3);
        check(c.equals(r)&&r.count(v->v==3)==4096,"sparse serialization");
        check(r.removeIf(v->v==3)&&r.pageCount()==1&&c.pageCount()==2,"prune independent copy");
        check(Arrays.equals(c.boundsY(0,0,16,16),new int[]{0,32}),"vertical meshing bounds");
        check(c.copy().equals(c),"copy");
        var filled=new Cells06(48,48,48);
        check(!filled.needsSurface(1,1,1),"empty page skips mesh");
        for(int i=0;i<filled.length;i++)filled.set(i,1);
        check(!filled.needsSurface(1,1,1)&&filled.needsSurface(0,1,1),"fully enclosed page skips mesh, boundary does not");
        filled.set((15*48+16)*48+16,0);
        check(filled.needsSurface(1,1,1),"new neighboring opening restores surface candidate");
        check(filled.pageCount()==27,"page counters");
        System.out.println("Cells06 sparse storage, compression, bounds and copy passed ("+bytes.size()+" serialized bytes).");
    }
}
