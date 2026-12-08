package maritime;

import java.nio.file.*;
import java.util.*;

/** Whole-model regression, using an isolated synthetic filesystem and no GUI. */
public final class Sailing05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static final Physics04.Ground SEA=new Physics04.Ground(){
        public boolean ready(MaritimeAge.V p){return true;}
        public boolean occupied(MaritimeAge.V p){return false;}
    };
    static int make(MaritimeInventory inv,MaritimeAge.World w,int recipe,int material,int count){
        var c=inv.crafting;c.selectRecipe(recipe,inv,w);
        for(int i=0;i<c.recipe().roles().size();i++){
            c.activeRole=i;c.assign(material,count*c.recipe().roles().get(i).quantity(),inv,w);
        }
        int result=c.craft(count,inv,w);c.clear();inv.sync(w);return result;
    }
    static long matter(MaritimeAge.World w,MaritimeInventory inv,Physics04 model,int material){
        long n=w.count(material);
        for(var e:inv.crafting.stock.entrySet())for(var ingredient:inv.crafting.part(e.getKey()).ingredients())
            if(ingredient.material()==material)n+=(long)e.getValue()*ingredient.quantity();
        for(var body:model.bodies.values())for(var block:body.blocks){
            if(!block.shaped()){if(block.material()==material)n++;}
            else for(var ingredient:block.part().ingredients())if(ingredient.material()==material)n+=ingredient.quantity();
        }
        return n;
    }
    public static void main(String[] args)throws Exception{
        check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null&&System.getProperty("maritime.root")!=null,"isolated paths required");
        check(!Files.exists(Build03.ROOT)&&!Files.exists(Build03.DATA),"fresh fixture");
        Files.createDirectories(Build03.ROOT);
        for(int i=0;i<96;i++){byte[] bytes=new byte[100+i];new Random(i).nextBytes(bytes);Files.write(Build03.ROOT.resolve(String.format("%03d.bin",i)),bytes);}
        var session=Build03.start();var w=session.world();var inv=session.inventory();var model=new Physics04(w,inv.crafting);
        int m=w.add(new byte[]{1,2,3,4,5,6,7},"ship material");w.give(m,200);inv.sync(w);
        long initial=matter(w,inv,model,m);
        int beam=make(inv,w,1,m,3),panel=make(inv,w,2,m,2),hinge=make(inv,w,3,m,1),rudder=make(inv,w,4,m,1),lever=make(inv,w,5,m,1);
        int start=w.region,east=start+1;double ox=RegionGrid.x(start),oz=RegionGrid.z(start);
        var rot=Physics04.Q.ID;var at=v(ox+45,Physics04.WATER+12,oz+20);
        var hull=model.place(m,at,rot,SEA);w.give(m,-1);
        var c=inv.crafting;
        var cross=Part05.snap(c.part(beam),new Part05.Socket(at.add(v(.5,0,0)),v(1,0,0)),rot,0);
        model.placeComponent(beam,cross,SEA,hull,hull.blocks.get(0).uid());
        var end=Part05.snap(c.part(beam),new Part05.Socket(cross.position().add(v(1.5,0,0)),v(1,0,0)),rot,0);
        model.placeComponent(beam,end,SEA,hull);
        var sail=Part05.snap(c.part(panel),new Part05.Socket(cross.position().add(v(0,.14,0)),v(0,1,0)),rot,0);
        model.placeComponent(panel,sail,SEA,hull);
        var house=Part05.snap(c.part(hinge),new Part05.Socket(end.position().add(v(1.5,0,0)),v(1,0,0)),rot,0);
        model.placeComponent(hinge,house,SEA,hull);
        var housing=hull.blocks.get(hull.blocks.size()-1);
        var pin=Part05.pinSocket(hull.center(housing),hull.orientation(housing),hull.center(housing).add(v(0,-.32,0)));
        var blade=Part05.snap(c.part(rudder),pin,rot,0);
        var rotor=model.placeArticulated(rudder,blade,SEA,hull,housing.uid(),pin);
        var shaft=rotor.blocks.get(0);
        var leverPose=Part05.snap(c.part(lever),new Part05.Socket(blade.position().add(v(-.1,-.1,0)),v(-1,0,0)),rot,0);
        model.placeComponent(lever,leverPose,SEA,rotor,shaft.uid());
        inv.sync(w);
        check(matter(w,inv,model,m)==initial,"matter conserved through craft and placement");
        var key=model.leverJoint(rotor,rotor.blocks.get(1).uid());check(key!=null,"lever finds hinge");
        model.connections.target(key,.35);
        try(var grid=new RegionGrid(w)){
            grid.radius(0);
            check(grid.count==Geography06.regionCount(4)&&grid.wanted(ox+24.,oz+24.).equals(List.of(start)),"radius zero baseline");
            var wanted=Sailing05.wanted(grid,model,ox+24,oz+24);
            check(wanted.contains(start)&&wanted.contains(east),"nearby ship requests region outside radius");
            check(Sailing05.regions(Sailing05.bounds(hull),grid.count).contains(east),"hull crosses region edge");
            check(Sailing05.regions(new Sailing05.Bounds(RegionGrid.WIDTH*MaritimeAge.W-2,0,RegionGrid.WIDTH*MaritimeAge.W+10,20),grid.count).equals(List.of(RegionGrid.WIDTH-1)),"clip partial last row");
            grid.step(wanted);long deadline=System.nanoTime()+60_000_000_000L;
            while(!grid.loaded.containsKey(east)&&System.nanoTime()<deadline){Thread.sleep(10);grid.step(wanted);}
            check(grid.loaded.containsKey(east),"neighbor region generated");
            var notReady=new Physics04.Ground(){
                public boolean ready(MaritimeAge.V p){return true;}
                public boolean occupied(MaritimeAge.V p){return false;}
                public boolean readyBody(Physics04.Body b){return b!=rotor;}
            };
            check(model.readyBodies(notReady).isEmpty(),"machine waits for every member footprint");
            model.grab(hull);model.release(true,SEA);check(model.readyBodies(SEA).size()==2,"dynamic machine restored");
            hull.velocity=v(12,0,0);rotor.velocity=v(12,0,0);
            check(Sailing05.wanted(grid,model,ox+44,oz+20).contains(east+1),"velocity prefetch beyond bow");
            grid.changed(grid.loaded.get(east));grid.flush();Build03.save(w,inv,dir->model.write(dir.resolve("physics.ma4"),v(44,15,20),0,0));
        }
        var saved=Build03.load();var restored=new Physics04(saved.world(),saved.inventory().crafting);
        var camera=restored.read(Build03.slot(Build03.active()).resolve("physics.ma4"));
        check(camera!=null&&camera.eye().equals(v(44,15,20)),"camera roundtrip");
        check(restored.bodies.size()==2&&restored.connections.hinges.size()==1,"joint snapshot roundtrip");
        check(restored.connections.hinges.get(key).target()==.35,"motor target retained");
        check(restored.bodies.values().stream().allMatch(b->b.state==Physics04.DYNAMIC),"dynamic state retained");
        check(matter(saved.world(),saved.inventory(),restored,m)==initial,"matter conserved after full snapshot");
        var restoredHull=restored.bodies.get(hull.id);
        check(restored.machine(restoredHull).size()==2,"connected machine survived snapshot");
        try(var grid=new RegionGrid(saved.world())){check(grid.restore(east)!=null,"streamed geology persisted");}
        System.out.println("Sailing05: whole-model manufacturing, attachment, prefetch, joint state and snapshot conservation passed.");
    }
}
