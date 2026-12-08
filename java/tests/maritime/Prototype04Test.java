package maritime;

import java.nio.file.*;
import java.io.*;
import java.util.*;
public class Prototype04Test {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static final Physics04.Ground SEA=new Physics04.Ground(){
        public boolean occupied(MaritimeAge.V p){return false;}
        public boolean ready(MaritimeAge.V p){return true;}
    };
    public static void main(String[] args)throws Exception{
        check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null,"isolated data path");
        Files.createDirectories(Build03.DATA);
        var w=new MaritimeAge.World();int light=w.add(new byte[8192],"light"),heavy=w.add(new byte[262144],"heavy");
        var p=new Physics04(w);
        var a=p.place(light,Physics04.v(0,8,0),Physics04.Q.ID,SEA);
        var b=p.place(light,Physics04.v(1,8,0),Physics04.Q.ID,SEA);
        var c=p.place(light,Physics04.v(2,8,0),Physics04.Q.ID,SEA);
        check(p.bodies.size()==3&&a.mesh(w).size()==24,"unbound independent cells");
        p.bind(a,b);p.bind(a,c);check(p.bodies.size()==1&&a.blocks.size()==3&&a.mesh(w).size()==64,"bonded exposed mesh");
        var net=a.surface(w);check(!net.normals().isEmpty(),"bonded geometry uses Surface Nets normals");
        var owners=new IdentityHashMap<MaritimeAge.V,Integer>();boolean shared=false;
        for(var t:net.triangles())for(var vertex:new MaritimeAge.V[]{t.a(),t.b(),t.c()}){
            int owner=RhombicMesh.cell(t.pick());Integer previous=owners.putIfAbsent(vertex,owner);
            if(previous!=null&&previous!=owner)shared=true;
        }
        check(shared,"bonded cells share surface vertices");
        var rotated=new Physics04.Body(100,Physics04.ZERO);var rotation=Physics04.Q.rotation(Physics04.v(0,1,0),.73);
        for(var block:a.blocks)rotated.blocks.add(new Physics04.Block(block.material(),rotation.turn(block.local()),rotation));
        var rotatedNet=rotated.surface(w);check(rotatedNet.triangles().size()==net.triangles().size()&&!rotatedNet.normals().isEmpty(),"rotated lattice shares Surface Nets");
        check(p.remove(a,1)==light&&p.bodies.size()==2,"bridge removal splits assembly");
        // Raw contact and collision use the actual FCC face geometry.
        for(int face=0;face<12;face++){
            var n=RhombicMesh.normal(face);
            check(!Physics04.rawOverlap(Physics04.ZERO,Physics04.Q.ID,n,Physics04.Q.ID),"face contact is legal");
            check(Physics04.rawOverlap(Physics04.ZERO,Physics04.Q.ID,Physics04.mul(n,.9),Physics04.Q.ID),"penetration rejected");
            check(!Physics04.rawOverlap(Physics04.ZERO,rotation,rotation.turn(n),rotation),"rotated face contact is legal");
        }
        check(Physics04.rawOverlap(Physics04.ZERO,Physics04.Q.ID,Physics04.v(.7,0,.7),Physics04.Q.ID),"diagonal overlap missed by old spherical test");
        check(Physics04.rawOverlap(Physics04.ZERO,Physics04.Q.ID,Physics04.ZERO,rotation),"differently oriented overlap");
        var radiusModel=new Physics04(w);
        var anchor=radiusModel.place(light,Physics04.v(0,8,0),Physics04.Q.ID,SEA);
        var loose=radiusModel.place(heavy,Physics04.v(1.4,8,.1),Physics04.Q.rotation(Physics04.v(0,1,0),.4),SEA);
        check(radiusModel.nearby(anchor,loose),"wand placement gap is within bond radius");
        var fixed=anchor.center(anchor.blocks.get(0));
        radiusModel.bind(anchor,loose,SEA);
        check(radiusModel.bodies.size()==1&&anchor.blocks.size()==2,"radius bond merges bodies");
        check(Physics04.length(Physics04.sub(anchor.center(anchor.blocks.get(0)),fixed))<1e-8,"anchor does not move");
        check(Math.abs(Physics04.length(Physics04.sub(anchor.center(anchor.blocks.get(1)),fixed))-1)<1e-8,"safe seating closes gap");
        check(!anchor.surface(w).normals().isEmpty(),"seated blocks share Surface Nets");
        var distant=radiusModel.place(light,Physics04.v(4,8,0),Physics04.Q.ID,SEA);
        boolean rejected=false;try{radiusModel.bind(anchor,distant,SEA);}catch(IllegalStateException ex){rejected=true;}
        check(rejected&&radiusModel.bodies.size()==2,"outside radius rejected");
        var noSeat=new Physics04.Ground(){public boolean occupied(MaritimeAge.V v){return false;}public boolean ready(MaritimeAge.V v){return true;}public boolean blocksSeat(MaritimeAge.V v){return true;}};
        var chain=new Physics04(w);
        var left=chain.place(light,Physics04.v(0,8,0),Physics04.Q.ID,SEA);
        var middle=chain.place(light,Physics04.v(1.4,8,0),Physics04.Q.ID,SEA);
        var right=chain.place(light,Physics04.v(2.8,8,0),Physics04.Q.ID,SEA);
        var oldMiddle=middle.pos;rejected=false;
        try{chain.bind(left,middle,noSeat);}catch(IllegalStateException ex){rejected=true;}
        check(rejected&&chain.bodies.size()==3&&middle.pos.equals(oldMiddle)&&chain.connections.rigid.isEmpty(),"blocked seating must not create invisible bond");
        chain.bind(left,middle,SEA);
        // Move the third cell back into the search radius.
        right.pos=Physics04.v(2.4,8,0);
        chain.bind(right,left,SEA);
        check(chain.bodies.size()==1&&right.blocks.size()==3&&!right.surface(w).normals().isEmpty(),"reverse selection snaps loose cell to established lattice");
        var construction=new Physics04(w);
        var foundation=construction.place(light,Physics04.v(20,8,0),Physics04.Q.ID,SEA);
        w.give(light,2);long base=foundation.blocks.get(0).uid();
        construction.deposit(light,Physics04.v(21,8,0),Physics04.Q.ID,SEA,foundation,base);
        check(w.count(light)==1&&construction.bodies.size()==1&&foundation.blocks.size()==2,"deposit consumes one and bonds");
        check(!foundation.surface(w).normals().isEmpty(),"deposit joins Surface Nets");
        rejected=false;try{construction.deposit(light,Physics04.v(22.4,8,0),Physics04.Q.ID,SEA,foundation,base);}catch(IllegalStateException ex){rejected=true;}
        check(rejected&&w.count(light)==1&&foundation.blocks.size()==2,"invalid deposit preserves stock");
        w.give(light,-1);
        var d=p.place(heavy,Physics04.v(10,Physics04.WATER-.1,0),Physics04.Q.ID,SEA);
        p.grab(a);p.follow(Physics04.v(0,Physics04.WATER-.4,0));p.release(true,SEA);
        p.grab(d);p.release(true,SEA);
        check(a.state==Physics04.DYNAMIC&&d.state==Physics04.DYNAMIC,"dynamic state");
        p.grab(a);p.follow(Physics04.v(20,10,2));p.release(false,SEA);
        var pos=a.pos;check(a.state==Physics04.FROZEN,"frozen state");
        Path snap=Build03.DATA.resolve("physics-test.ma4");p.write(snap,Physics04.v(1,2,3),.2f,.3f);
        var restored=new Physics04(w);var cam=restored.read(snap);
        check(restored.bodies.size()==p.bodies.size()&&restored.bodies.get(a.id).pos.equals(pos)&&cam.eye().equals(Physics04.v(1,2,3)),"snapshot roundtrip");
        var q=Physics04.Q.rotation(Physics04.v(0,1,0),Math.PI/2);var x=q.turn(Physics04.v(1,0,0));check(Math.abs(x.z()+1)<1e-8,"rotation");
        check(Material04.name(w.materials.get(light).genome).matches("[a-z]+-[a-z]+"),"material name");
        var im=Material04.spectrum(w.materials.get(light).genome.sound());check(im.getWidth()==160&&im.getHeight()==96,"spectrogram");
        var controls=new Controls04();controls.bind(Controls04.FLIGHT,300);
        check(new Controls04().key(Controls04.FLIGHT)==300,"saved binding");
        boolean conflict=false;try{controls.bind(Controls04.FLIGHT,controls.key(Controls04.SAVE));}catch(IllegalArgumentException ex){conflict=true;}check(conflict,"key conflict");
        w.give(light,6);
        Path old=Build03.DATA.resolve("old-inventory");
        try(var o=new DataOutputStream(Files.newOutputStream(old))){
            o.writeInt(0x4D414932);for(int n:new int[]{8,1,light,0,0,0,0,0,36})o.writeInt(n);
            for(int i=0;i<36;i++){if(i==8){o.writeInt(2);o.writeInt(light);o.writeInt(0);o.writeInt(6);}else o.writeInt(0);}
        }
        var inv=MaritimeInventory.load(old,w);
        check(inv.slots.size()==MaritimeInventory.HOTBAR+MaritimeInventory.PAGE&&inv.slots.get(MaritimeInventory.TOOLS).item().a()==light&&inv.slots.get(MaritimeInventory.TOOLS).count()==6,"old inventory migration");
        check(inv.selected==MaritimeInventory.TOOLS&&inv.material==light,"legacy selected supply");
        inv.selectSupply(MaritimeInventory.HOTBAR-1);check(inv.selected==MaritimeInventory.HOTBAR-1,"lower hotbar selectable");
        int hammer=-1;for(int i=0;i<MaritimeInventory.TOOLS;i++){var stack=inv.slots.get(i);if(stack!=null&&stack.item().equals(MaritimeInventory.tool(4)))hammer=i;}
        check(hammer>=0,"hammer accessible");inv.selectTool(hammer);inv.selectSupply(MaritimeInventory.TOOLS);
        check(inv.tool==4&&inv.material==light,"material selection keeps hammer equipped");
        w.give(heavy,2);w.give(light,-6);inv.sync(w);check(inv.material==0&&inv.tool==4,"depleted construction material not substituted");
        w.give(light,6);inv.sync(w);
        // Prototype 04 mixed 20-slot layout with reordered tools, split stacks
        // and a material outside the first ten old positions.
        Path mixed=Build03.DATA.resolve("mixed-inventory");
        try(var o=new DataOutputStream(Files.newOutputStream(mixed))){
            o.writeInt(0x4D414934);for(int n:new int[]{18,4,light,0,0,0,0,0,50})o.writeInt(n);
            for(int i=0;i<50;i++){
                if(i==1||i==12){o.writeInt(1);o.writeInt(i==1?4:1);o.writeInt(0);o.writeInt(1);}
                else if(i==18||i==25){o.writeInt(2);o.writeInt(light);o.writeInt(0);o.writeInt(3);}
                else if(i==4){o.writeInt(2);o.writeInt(heavy);o.writeInt(0);o.writeInt(2);}
                else o.writeInt(0);
            }
        }
        var migrated=MaritimeInventory.load(mixed,w);
        check(migrated.tool==4&&migrated.toolSlot()==0&&migrated.material==light,"mixed layout tool order and selection");
        int total=0;for(int i=0;i<migrated.slots.size();i++){var stack=migrated.slots.get(i);check(MaritimeInventory.accepts(i,stack),"row type");if(stack!=null&&stack.item().equals(MaritimeInventory.material(light)))total+=stack.count();}
        check(total==6,"mixed layout split quantities preserved");
        Build03.save(w,inv,dir->p.write(dir.resolve("physics.ma4"),Physics04.v(1,2,3),0,0));
        var session=Build03.load();var world2=session.world();var p2=new Physics04(world2);p2.read(Build03.slot(Build03.active()).resolve("physics.ma4"));
        check(p2.bodies.size()==p.bodies.size()&&world2.count(light)==6,"atomic snapshot carries bodies and inventory");
        System.out.println("Prototype 4 assembly states, camera, inventory migration, control binding, spectrogram and save tests passed.");
    }
}
