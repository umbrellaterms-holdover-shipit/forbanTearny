package maritime;

import java.util.*;
/** Runs against real Jolt native libraries, not mocks. */
public class Jolt04Test {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static final Physics04.Ground READY=new Physics04.Ground(){
        public boolean occupied(MaritimeAge.V p){return false;}
        public boolean ready(MaritimeAge.V p){return true;}
    };
    public static void main(String[] args)throws Exception{
        if(!Boolean.getBoolean("maritime.test"))throw new IllegalStateException("Use test-jolt.bat");
        // Keep the old water and zero-gravity motor checks isolated from air.
        System.setProperty("maritime.airDensity","0");
        Jolt04.loadNative();
        var w=new MaritimeAge.World();int light=w.add(new byte[1024],"light"),heavy=w.add(new byte[262144],"heavy");
        var model=new Physics04(w);
        double floor=Physics04.WATER+3;
        var p=Physics04.v(0,floor+Jolt04.EYE+Scale06.cells(1.),0);
        try(var jolt=new Jolt04(model,p)){
            // Walking must be tested above sea level, not on the seabed.
            var a=Physics04.v(-40,floor,-40);var b=Physics04.v(-40,floor,40);var c=Physics04.v(40,floor,40);var d=Physics04.v(40,floor,-40);
            jolt.terrain(0,0,List.of(new MaritimeAge.Tri(a,b,c,0,0),new MaritimeAge.Tri(a,c,d,0,0)),Physics04.ZERO);
            var stop=new Jolt04.Input(0,0,false,false,false,0,0);
            for(int i=0;i<180;i++)p=jolt.advance(1./60,p,false,stop,READY);
            check(Math.abs(p.y()-floor-Jolt04.EYE)<.15,"character settles on triangle mesh: "+p);
            var start=p;var walk=new Jolt04.Input(2,0,false,false,false,0,0);
            for(int i=0;i<120;i++)p=jolt.advance(1./60,p,false,walk,READY);
            check(p.x()>start.x()+2,"horizontal walking: "+p);
            var jump=new Jolt04.Input(0,0,true,false,false,0,0);
            p=jolt.advance(1./60,p,false,jump,READY);double top=p.y();
            for(int i=0;i<25;i++){p=jolt.advance(1./60,p,false,stop,READY);top=Math.max(top,p.y());}
            check(top>floor+Jolt04.EYE+.4,"jump");
            jolt.removeTerrain(0); // Free water for the floating-body tests.
            var raft=model.place(light,Physics04.v(12,Physics04.WATER-.4,0),Physics04.Q.ID,READY);
            var second=model.place(light,Physics04.v(13,Physics04.WATER-.4,0),Physics04.Q.ID,READY);
            model.bind(raft,second);model.grab(raft);model.release(true,READY);
            var sink=model.place(heavy,Physics04.v(-12,Physics04.WATER,0),Physics04.Q.ID,READY);model.grab(sink);model.release(true,READY);
            for(int i=0;i<240;i++)p=jolt.advance(1./60,p,false,stop,READY);
            check(raft.pos.y()>Physics04.WATER-.4&&sink.pos.y()<Physics04.WATER-1,"buoyancy and native rigid bodies");
            check(raft.blocks.size()==2,"compound body remains bonded");
            model.grab(raft);jolt.sync(READY);check(!jolt.live.containsKey(raft.id),"held object collider removed");
            model.follow(Physics04.v(15,10,0));model.release(false,READY);jolt.sync(READY);check(jolt.live.containsKey(raft.id),"frozen collider restored");
            // Exercise a real manufactured hinge with noncentral attachment frames.
            // Remove gravity for this controlled motor test, above the water.
            jolt.system.setGravity(0,0,0);
            var inv=new MaritimeInventory();var craft=inv.crafting;
            var articulated=new Physics04(w,craft);
            w.give(light,100);w.give(heavy,100);inv.sync(w);
            int[] ids=new int[3];int[] recipes={3,1,5};
            for(int k=0;k<recipes.length;k++){
                craft.selectRecipe(recipes[k],inv,w);craft.assign(light,12,inv,w);
                if(craft.recipe().roles().size()>1){craft.activeRole=1;craft.assign(heavy,12,inv,w);}
                ids[k]=craft.craft(1,inv,w);craft.clear();inv.sync(w);
            }
            var origin=Physics04.v(30,12,0);var rot=Physics04.Q.ID;
            var housing=articulated.placeComponent(ids[0],new Part05.Pose(origin,rot),READY,null);
            long pinId=housing.blocks.get(0).uid();
            var pin=Part05.pinSocket(origin,rot,origin.add(Physics04.v(0,.32,0)));
            var beamPose=Part05.snap(craft.part(ids[1]),pin,rot,0);
            var rotor=articulated.placeArticulated(ids[1],beamPose,READY,housing,pinId,pin);
            check(articulated.machine(housing).size()==2,"articulated placement creates separate body");
            var leverPose=Part05.snap(craft.part(ids[2]),new Part05.Socket(beamPose.position().add(Physics04.v(0,.14,0)),Physics04.v(0,1,0)),rot,0);
            articulated.placeComponent(ids[2],leverPose,READY,rotor,rotor.blocks.get(0).uid());
            long leverId=rotor.blocks.get(1).uid();
            var edge=articulated.leverJoint(rotor,leverId);check(edge!=null,"lever finds rotating side");
            try(var motorWorld=new Jolt04(articulated,Physics04.v(0,20,0))){
                motorWorld.system.setGravity(0,0,0);
                articulated.grab(housing);articulated.release(true,READY);motorWorld.sync(READY);
                check(motorWorld.joints.size()==1,"native hinge created");
                craft.clear();articulated.connections.target(edge,.7);
                var camera=Physics04.v(0,20,0);
                for(int i=0;i<360;i++)camera=motorWorld.advance(1./60,camera,true,stop,READY);
                check(Math.abs(motorWorld.hingeAngle(edge)-.7)<.2,"motor reaches target: "+motorWorld.hingeAngle(edge));
                var h=articulated.connections.hinges.get(edge);
                var pa=articulated.part(housing,h.a());var pb=articulated.part(rotor,h.b());
                var anchorA=housing.center(pa).add(housing.orientation(pa).turn(h.anchorA()));
                var anchorB=rotor.center(pb).add(rotor.orientation(pb).turn(h.anchorB()));
                check(Physics04.length(Physics04.sub(anchorA,anchorB))<.12,"hinge anchors remain together");
                articulated.grab(rotor);motorWorld.sync(READY);
                check(motorWorld.joints.isEmpty()&&motorWorld.live.isEmpty(),"grab removes both native bodies and hinge");
                articulated.release(false,READY);motorWorld.sync(READY);
                check(motorWorld.live.size()==2&&motorWorld.joints.isEmpty(),"freeze restores rigid colliders");
                articulated.grab(housing);articulated.release(true,READY);motorWorld.sync(READY);
                check(motorWorld.joints.size()==1&&Math.abs(motorWorld.hingeAngle(edge)-.7)<.25,"recreate constraint without resetting angle");
                // A missing collider under either endpoint must suspend the
                // complete machine; restoring terrain recreates both bodies.
                var unloaded=new Physics04.Ground(){
                    public boolean occupied(MaritimeAge.V point){return false;}
                    public boolean ready(MaritimeAge.V point){return true;}
                    public boolean readyBody(Physics04.Body body){return body!=rotor;}
                };
                motorWorld.sync(unloaded);
                check(motorWorld.live.isEmpty()&&motorWorld.joints.isEmpty(),"unready partner suspends complete native machine");
                motorWorld.sync(READY);
                check(motorWorld.live.size()==2&&motorWorld.joints.size()==1,"streaming restores native machine");
                check(Math.abs(motorWorld.hingeAngle(edge)-.7)<.25,"streaming preserves relative angle");
                var file=java.nio.file.Files.createTempFile("hinge05",".save");
                try{
                    articulated.write(file,camera,0,0);var restored=new Physics04(w,craft);restored.read(file);
                    check(restored.connections.hinges.equals(articulated.connections.hinges),"dynamic hinge save frame and target");
                    check(restored.bodies.values().stream().allMatch(x->x.state==Physics04.DYNAMIC),"dynamic machine restored");
                }finally{java.nio.file.Files.deleteIfExists(file);}
            }
            System.setProperty("maritime.airDensity","79");
            System.setProperty("maritime.windSpeed","5.5");
            var airInventory=new MaritimeInventory();var airModel=new Physics04(w,airInventory.crafting);
            int helium=w.add(new byte[20],"very light");
            var floaty=airModel.place(helium,Physics04.v(30,Physics04.WATER+8,0),Physics04.Q.ID,READY);
            var heavyAir=airModel.place(heavy,Physics04.v(50,Physics04.WATER+8,0),Physics04.Q.ID,READY);
            airModel.grab(floaty);airModel.release(true,READY);airModel.grab(heavyAir);airModel.release(true,READY);
            double initialY=floaty.pos.y(),initialX=floaty.pos.x(),heavyY=heavyAir.pos.y();
            try(var airWorld=new Jolt04(airModel,Physics04.v(0,20,0))){
                var camera=Physics04.v(0,20,0);
                for(int i=0;i<120;i++)camera=airWorld.advance(1./60,camera,true,stop,READY);
                check(floaty.pos.y()>initialY+1,"light matter rises in air");
                check(floaty.pos.x()>initialX+.1,"wind accelerates light matter");
                check(heavyAir.pos.y()<heavyY,"dense matter falls in air");
                // Compare identical panels exposed broadside and edge-on to
                // approximately the same wind. No vehicle-specific thrust.
                w.give(light,100);airInventory.sync(w);
                var ac=airInventory.crafting;ac.selectRecipe(2,airInventory,w);
                ac.assign(light,12,airInventory,w);ac.activeRole=1;ac.assign(light,4,airInventory,w);
                int panel=ac.craft(2,airInventory,w);ac.clear();airInventory.sync(w);
                double y=Physics04.WATER+12;
                var broadPose=new Part05.Pose(Physics04.v(70,y,0),Physics04.Q.rotation(Physics04.v(0,1,0),Math.PI/2));
                var edgePose=new Part05.Pose(Physics04.v(70,y,10),Physics04.Q.ID);
                var broad=airModel.placeComponent(panel,broadPose,READY,null);
                var edge=airModel.placeComponent(panel,edgePose,READY,null);
                airModel.grab(broad);airModel.release(true,READY);airModel.grab(edge);airModel.release(true,READY);
                airWorld.system.setGravity(0,0,0);
                for(int i=0;i<120;i++)camera=airWorld.advance(1./60,camera,true,stop,READY);
                double wideTravel=broad.pos.x()-70,edgeTravel=edge.pos.x()-70;
                check(wideTravel>edgeTravel+.02,"native panel orientation changes wind acceleration: "+wideTravel+" vs "+edgeTravel);

            }
            System.out.println("Jolt native mesh walking, jumping, compound body, buoyancy, wand, motor, atmosphere and directional panel tests passed.");
        }
    }
}
