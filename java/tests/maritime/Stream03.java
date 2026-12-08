package maritime;

import java.nio.file.*;
import java.util.*;
public class Stream03 {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args)throws Exception{
  check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null&&System.getProperty("maritime.root")!=null,"isolated test paths");
  check(!Files.exists(Build03.ROOT)&&!Files.exists(Build03.DATA),"fresh fixture");
  Files.createDirectories(Build03.ROOT);
  for(int i=0;i<72;i++){byte[] data=new byte[100+i];new Random(i).nextBytes(data);Files.write(Build03.ROOT.resolve(String.format("%03d.bin",i)),data);}
  var s=Build03.start();var master=s.world();var inv=s.inventory();
  Cells06 edited;int stockId,oldCount;int start=master.region,east=start+1,west=start-1;
  double ox=RegionGrid.x(start),oz=RegionGrid.z(start);
  try(var grid=new RegionGrid(master)){
   check(grid.count==Geography06.regionCount(3)&&grid.radius==1,"default settings");
   check(grid.at(ox+48.1,oz)==east&&grid.at(ox-.1,oz)==west&&grid.at(-.1,0)==-1,"continuous coordinates");
   check(grid.wanted(start).containsAll(List.of(start,east,west)),"first ring");
   var eastFirst=grid.wanted(ox+24.,oz+24.,1,0);var westFirst=grid.wanted(ox+24.,oz+24.,-1,0);
   check(eastFirst.get(0)==start&&eastFirst.indexOf(east)<eastFirst.indexOf(west)&&westFirst.indexOf(west)<westFirst.indexOf(east),"travel priority preserves current region");
   check(new HashSet<>(eastFirst).equals(new HashSet<>(westFirst)),"priority leaves membership unchanged");
   grid.radius(0);
   check(grid.wanted(ox+24.,oz+24.).equals(List.of(start)),"radius zero interior");
   check(grid.wanted(ox+44.,oz+24.).equals(List.of(start,east)),"radius zero edge prefetch");
   check(grid.wanted(ox+50.,oz+24.).equals(List.of(east,start)),"previous chunk kept near boundary");
   var obsolete=new java.util.concurrent.CompletableFuture<MaritimeAge.World>();
   grid.pending.put(west,new RegionGrid.Job(obsolete,System.currentTimeMillis()));
   grid.step(grid.wanted(ox+44.,oz+24.));
   check(obsolete.isCancelled()&&!grid.pending.containsKey(west)&&!grid.failed.containsKey(west),"obsolete region canceled without failure");
   long deadline=System.nanoTime()+60_000_000_000L;
   while(!grid.loaded.containsKey(east)&&System.nanoTime()<deadline){Thread.sleep(5);grid.step(grid.wanted(ox+44.,oz+24.));}
   check(grid.loaded.containsKey(east),"background generation");
   var view=grid.loaded.get(east);check(view.owner==master&&view.materials==master.materials&&view.stock==master.stock,"shared material and inventory");
   int i=0;while(view.cells.get(i)==0)i++;stockId=view.cells.get(i);oldCount=master.count(stockId);
   view.cells.set(i,0);view.give(stockId,1);grid.changed(view);
   edited=view.cells.copy();grid.unload(east);check(!grid.loaded.containsKey(east),"unloaded");
   check(master.count(stockId)==oldCount+1,"cross region inventory");
   grid.textures(false);grid.radius(2);check(grid.wanted(start).containsAll(List.of(start,east,west)),"radius changed");
   // A deliberately unfinished neighboring request must not prevent the
   // second worker from generating an unrelated requested region.
   var stalled=new java.util.concurrent.CompletableFuture<MaritimeAge.World>();
   grid.pending.put(east,new RegionGrid.Job(stalled,System.currentTimeMillis()));
   grid.step(grid.wanted(start));
   deadline=System.nanoTime()+60_000_000_000L;
   while(!grid.loaded.containsKey(west)&&System.nanoTime()<deadline){Thread.sleep(5);grid.step(grid.wanted(start));}
   check(grid.loaded.containsKey(west)&&grid.pending.containsKey(east),"stalled neighbor does not starve another");
   stalled.completeExceptionally(new java.io.IOException("simulated import failure"));
   grid.step(grid.wanted(start));check(grid.failed.containsKey(east),"failure recorded");
   grid.radius(2);grid.step(grid.wanted(start));
   check(grid.loaded.containsKey(east)&&!grid.failed.containsKey(east),"radius change retries preserved region");
   grid.flush();inv.sync(master);Build03.save(master,inv);
  }
  var loaded=Build03.load();try(var grid=new RegionGrid(loaded.world())){
   check(grid.radius==2&&!grid.textures,"radius and texture toggle persisted");
   var view=grid.restore(east);check(view.cells.equals(edited),"edits persisted across restart");
   check(view.count(stockId)==oldCount+1,"inventory persisted");
  }
  System.out.println("Streaming coordinates, background generation, shared materials, eviction and settings tests passed.");
 }
}
