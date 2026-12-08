package maritime;

import java.nio.file.*;
import java.util.*;
public class Integration03 {
 static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
 static String key(MaritimeAge.Tri t){return t.pick()+":"+p(t.a())+":"+p(t.b())+":"+p(t.c());}
 static String p(MaritimeAge.V p){return Math.round(p.x()*1e8)+","+Math.round(p.y()*1e8)+","+Math.round(p.z()*1e8);}
 public static void main(String[] args)throws Exception{
  check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.root")!=null&&System.getProperty("maritime.data")!=null,"isolated fixture paths required");
  check(!Files.exists(Build03.ROOT)&&!Files.exists(Build03.DATA),"fixture paths must be new");
  for(int i=0;i<60;i++){var dir=Files.createDirectories(Build03.ROOT.resolve(i<30?"alpha":"beta").resolve("sub"));byte[] bytes=new byte[i==0?2_000_000:400+i];new Random(i).nextBytes(bytes);Files.write(dir.resolve(String.format("%03d.bin",i)),bytes);}
  var session=Build03.start();var w=session.world();var inv=session.inventory();check(Build03.catalog.size()==60,"catalogue size");check(w.materials.stream().filter(Objects::nonNull).anyMatch(m->m.genome.size>1_048_576),"large genome loaded");
  int i=0;while(w.cells.get(i)==0)i++;w.give(w.cells.get(i),1);w.cells.set(i,0);inv.sync(w);Cells06 expected=w.cells.copy();int old=w.region;var stock=new TreeMap<>(w.stock);
  Build03.visit(w,old+1);check(w.region==old+1,"region travel");Build03.save(w,inv);var loaded=Build03.load();var r=loaded.world();r.rhombic=true;Build03.visit(r,old);check(expected.equals(r.cells)&&stock.equals(r.stock),"cross-region persistence");
  var whole=new RhombicMesh(r);var all=new HashSet<String>();for(var t:whole.triangles)all.add(key(t));var chunks=new HashSet<String>();int count=0;for(int z=0;z<48;z+=16)for(int x=0;x<48;x+=16){var m=new RhombicMesh(r,x,z,x+16,z+16);for(var t:m.triangles)chunks.add(key(t));count+=m.triangles.size();}check(chunks.equals(all)&&count==whole.triangles.size(),"chunk seam positions and counts");
  System.out.println("Real-file fixture, >1 MiB genome, region travel, saved edits, and chunk seam positions passed. "+count+" triangles.");
 }
}
