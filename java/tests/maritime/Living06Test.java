package maritime;

import java.nio.file.*;
import java.util.*;

public final class Living06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("maritime-live-").toRealPath();
        Path root=Files.createDirectory(base.resolve("source")),data=base.resolve("world");
        System.setProperty("maritime.root",root.toString());
        System.setProperty("maritime.data",data.toString());
        Path a=Files.write(root.resolve("a"),new byte[]{1,2,3}),b=Files.write(root.resolve("b"),new byte[]{1,2,3});
        var ga=Genome.importFile(a);var gb=Genome.importFile(b);
        check(ga.natural&&ga.path.equals(a)&&!Files.exists(data),"natural reads create no world files");
        check(ga.hash.equals(gb.hash)&&!ga.identity().equals(gb.identity()),"same bytes retain separate source identities");
        var w=new MaritimeAge.World();int ia=w.add(ga,"a"),ib=w.add(gb,"b");
        var child=Genome.cross(ga,gb,gb,0);
        int ic=w.add(child,"child");
        check(!child.natural&&Files.exists(child.path)&&child.path.startsWith(data),"generated genome persists locally");
        check(ia!=ib&&ia!=ic&&ib!=ic,"natural and generated IDs distinct");
        w.cells.set(0,ia);w.cells.set(1,ib);w.cells.set(2,ic);w.give(ia,4);w.give(ib,5);w.give(ic,6);
        w.seeds.add(new MaritimeAge.Seed(ia,ib));w.crops.put(0,new MaritimeAge.Crop(0,ic,0));
        Path save=data.resolve("fixture.ma3");w.save(save);
        Files.write(a,new byte[]{4,5,6,7});Files.delete(b);
        var restored=MaritimeAge.World.load(save);
        check(restored.materials.get(ia).genome.size==4&&!restored.materials.get(ia).genome.hash.equals(ga.hash),"edited source refreshed");
        check(restored.cells.get(0)==ia&&restored.count(ia)==4,"edited matter remains in place");
        check(restored.missing(ib)&&restored.cells.get(1)==0&&restored.count(ib)==0&&restored.seeds.isEmpty(),"deleted matter removed");
        check(restored.cells.get(2)==ic&&restored.count(ic)==6&&Arrays.equals(restored.materials.get(ic).genome.sample(3),new byte[]{1,2,3}),"generated offspring independent");
        try(var blobs=Files.list(Genome.store())){check(blobs.count()==1,"only generated genome bytes in store");}
        check(Arrays.equals(Files.readAllBytes(a),new byte[]{4,5,6,7})&&!Files.exists(b),"source not modified by game");
        System.out.println("Living06: no source copies, source identities, edit/delete reconciliation and generated persistence passed.");
    }
}
