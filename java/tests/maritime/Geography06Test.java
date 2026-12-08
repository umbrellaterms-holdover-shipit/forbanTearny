package maritime;

import java.nio.file.*;
import java.util.*;
public final class Geography06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Path data=Files.createTempDirectory("maritime-geography-");
        System.setProperty("maritime.data",data.toString());
        var w=new MaritimeAge.World();w.rhombic=true;w.region=Geography06.center(0);
        var ids=new ArrayList<Integer>();
        for(int i=0;i<8;i++){byte[] bytes=new byte[257+i];new Random(31+i).nextBytes(bytes);ids.add(w.add(bytes,"fixture"+i));}
        var plan=Geography06.plan(w,ids);long start=System.nanoTime();
        Geography06.generate(w,plan,null);
        int peak=-1,roofed=0;
        for(int z=0;z<MaritimeAge.D;z++)for(int x=0;x<MaritimeAge.W;x++){
            int top=w.cells.highest(x,z);peak=Math.max(peak,top);
            for(int y=MaritimeAge.WATER+1;y<top-8;y++)
                if(w.get(x,y,z)==0&&w.get(x,y+8,z)==0&&w.get(x,y-1,z)!=0)roofed++;
        }
        double height=(peak-MaritimeAge.WATER)*Scale06.METRES_PER_CELL*RhombicMesh.H;
        check(height>25,"mountain above sea: "+height);check(roofed>0,"roofed cave floors");
        var occupied=new HashSet<Integer>();w.cells.each((i,v)->occupied.add(v));
        check(occupied.size()>1,"competitive materials");
        var repeat=new MaritimeAge.World(w);repeat.region=w.region;Geography06.generate(repeat,Geography06.plan(w,ids),null);
        check(repeat.cells.equals(w.cells),"deterministic terrain");
        var ocean=new MaritimeAge.World(w);ocean.region=0;Geography06.generate(ocean,plan,null);
        check(ocean.cells.pageCount()==0,"ocean corridor");
        check(Geography06.province(w.region)==0&&Geography06.province(Geography06.center(1))==1,"province layout");
        check((RegionGrid.x(Geography06.center(1))-RegionGrid.x(w.region))*Scale06.METRES_PER_CELL==96,"distant island spacing");
        var alt=Geography06.plan(w,List.of(ids.get(7),ids.get(6)));
        check(!alt.equals(plan),"source genomes alter geographic expression");
        System.out.printf(java.util.Locale.ROOT,"Geography06 peak %.2f m, %d roofed cave floor sites, %d materials, %d solid cells, %d pages, %.2fs fixture%n",height,roofed,occupied.size(),w.cells.count(v->true),w.cells.pageCount(),(System.nanoTime()-start)/1e9);
    }
}
