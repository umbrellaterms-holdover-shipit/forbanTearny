package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class Part05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void near(double a,double b,String why){check(Math.abs(a-b)<1e-7,why+": "+a+" != "+b);}
    static final Physics04.Ground SEA=new Physics04.Ground(){
        public boolean ready(MaritimeAge.V p){return true;}
        public boolean occupied(MaritimeAge.V p){return false;}
    };
    static int make(int recipe,int a,int b,MaritimeInventory inv,MaritimeAge.World w){
        var c=inv.crafting;c.selectRecipe(recipe,inv,w);c.assign(a,48,inv,w);
        if(c.recipe().roles().size()>1){c.activeRole=1;c.assign(b,48,inv,w);}
        int id=c.craft(8,inv,w);c.clear();inv.sync(w);return id;
    }
    static Part05.Pose pose(double x,double y,double z){return new Part05.Pose(Physics04.v(x,y,z),Physics04.Q.ID);}
    static Part05.Pose snap(Craft05.Part part,double x,double y,double z,double nx,double ny,double nz){
        return Part05.snap(part,new Part05.Socket(Physics04.v(x,y,z),Physics04.v(nx,ny,nz)),Physics04.Q.ID,0);
    }
    public static void main(String[] args)throws Exception{
        check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null,"isolated test data");
        var w=new MaritimeAge.World();int a=w.add(new byte[]{1},"a"),b=w.add(new byte[]{2,3},"b");
        w.give(a,1000);w.give(b,1000);var inv=new MaritimeInventory();inv.sync(w);
        int post=make(0,a,b,inv,w),beam=make(1,a,b,inv,w),panel=make(2,a,b,inv,w),hinge=make(3,a,b,inv,w),rudder=make(4,a,b,inv,w),lever=make(5,a,b,inv,w);
        var c=inv.crafting;var p=new Physics04(w,c);
        var postBody=p.placeComponent(post,pose(0,10,0),SEA,null);
        var top=snap(c.part(post),0,11,0,0,1,0);near(top.position().y(),12,"post extension");
        p.placeComponent(post,top,SEA,postBody);check(postBody.blocks.size()==2,"post attached");
        var beamBody=p.placeComponent(beam,pose(10,10,0),SEA,null);
        var end=snap(c.part(beam),11.5,10,0,1,0,0);near(end.position().x(),13,"crossbar extension");
        p.placeComponent(beam,end,SEA,beamBody);check(beamBody.blocks.size()==2,"beam attached");
        var panelBody=p.placeComponent(panel,pose(20,10,0),SEA,null);
        var edge=Part05.nearestSocket(c.part(panel),Physics04.v(20,10,0),Physics04.Q.ID,Physics04.v(21.4,10.4,.04));
        check(edge.normal().equals(Physics04.v(1,0,0)),"edge aiming on broad panel face");
        var side=snap(c.part(panel),21.5,10,0,1,0,0);near(side.position().x(),23,"panel side extension");
        p.placeComponent(panel,side,SEA,panelBody);
        var below=snap(c.part(panel),20,9,0,0,-1,0);near(below.position().y(),8,"panel vertical extension");
        p.placeComponent(panel,below,SEA,panelBody);
        check(panelBody.blocks.size()==3,"panels attach in two dimensions");
        check(!p.canPlaceComponent(panel,pose(20,10,0),SEA),"overlapping panel rejected");
        int before=c.stock.get(panel);boolean failed=false;
        try{p.placeComponent(panel,pose(20,10,0),SEA,null);}catch(IllegalStateException ex){failed=true;}
        check(failed&&c.stock.get(panel)==before,"failed placement consumes nothing");
        var hull=p.place(a,Physics04.v(30,10,0),Physics04.Q.ID,SEA);
        var deck=snap(c.part(post),30.5,10,0,1,0,0);
        p.placeComponent(post,deck,SEA,hull);check(hull.blocks.size()==2&&hull.blocks.get(1).shaped(),"raw and manufactured shapes coexist");
        check(hull.surface(w).triangles().stream().anyMatch(t->RhombicMesh.cell(t.pick())==1),"mixed surface includes manufactured geometry");
        var rudderBody=p.placeComponent(rudder,pose(40,10,0),SEA,null);
        var ext=snap(c.part(panel),41,9.55,0,1,0,0);
        p.placeComponent(panel,ext,SEA,rudderBody);check(rudderBody.blocks.size()==2,"rudder panel extension");
        p.placeComponent(hinge,pose(50,10,0),SEA,null);p.placeComponent(lever,pose(55,10,0),SEA,null);
        var part=c.part(panel);double sum=0;for(var box:Part05.boxes(part))sum+=Part05.inertialBoxMass(part,box,w);
        near(sum,part.mass(w),"constituent mass conservation");
        var orientations=new HashSet<String>();
        for(int i=0;i<24;i++){
            var q=Part05.freeRotation(i);var x=q.turn(Physics04.v(1,0,0));var y=q.turn(Physics04.v(0,1,0));
            near(Physics04.length(x),1,"rotation length");
            orientations.add(Math.round(x.x())+","+Math.round(x.y())+","+Math.round(x.z())+"/"+Math.round(y.x())+","+Math.round(y.y())+","+Math.round(y.z()));
        }
        check(orientations.size()==24,"24 unique orientations");
        p.grab(postBody);p.follow(Physics04.v(0,20,0));p.release(false,SEA);
        int recover=postBody.blocks.size()-1;before=c.stock.get(post);p.recoverComponent(postBody,recover);
        check(c.stock.get(post)==before+1,"recover exact composite identity");
        Path save=Files.createTempFile("part05",".save");
        try{
            p.write(save,Physics04.v(1,2,3),0,0);var restored=new Physics04(w,c);
            restored.read(save);check(restored.bodies.size()==p.bodies.size(),"body count restored");
            var savedPanel=restored.bodies.get(panelBody.id);check(savedPanel.blocks.size()==3&&savedPanel.blocks.get(0).component()==panel,"component reference restored");
            near(savedPanel.mass(w),3*c.part(panel).mass(w),"saved composite mass");
        }finally{Files.deleteIfExists(save);}
        System.out.println("Part05: component placement, extensions, collision, mass, recovery and persistence passed.");
    }
}
