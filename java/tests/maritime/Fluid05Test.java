package maritime;

import java.util.*;

public final class Fluid05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void near(double a,double b,double eps,String why){check(Math.abs(a-b)<eps,why+": "+a+" vs "+b);}
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static final MaritimeAge.V ZERO=v(0,0,0);
    static final Atmosphere05 CALM=new Atmosphere05(0,36,0,0,1);
    static Physics04.Body part(String name){
        var body=new Physics04.Body(1,ZERO);
        var part=new Craft05.Part(name,List.of(new Craft05.Ingredient("Surface",1,3),new Craft05.Ingredient("Frame",2,1)));
        body.blocks.add(new Physics04.Block(1,ZERO,Physics04.Q.ID,1,part));
        return body;
    }
    static List<Fluid05.Load> loads(List<Fluid05.Patch> faces,MaritimeAge.V velocity,MaritimeAge.V spin,double mass){
        return Fluid05.loads(faces,ZERO,Physics04.Q.ID,ZERO,velocity,spin,CALM,100,65536,0,mass,1./60);
    }
    static MaritimeAge.V sum(List<Fluid05.Load> loads){
        var f=ZERO;for(var l:loads)f=f.add(l.force());return f;
    }
    static MaritimeAge.V torque(List<Fluid05.Load> loads){
        var f=ZERO;for(var l:loads)f=f.add(Physics04.cross(l.point(),l.force()));return f;
    }
    public static void main(String[] args){
        var rectangle=List.of(v(-1,-1,0),v(1,-1,0),v(1,1,0),v(-1,1,0));
        var wet=Fluid05.submerged(rectangle,0);
        near(wet.area(),2,1e-8,"half-submerged area");near(wet.center().y(),-.5,1e-8,"submerged center");
        near(Fluid05.submerged(rectangle,-2).area(),0,1e-8,"dry face");
        near(Fluid05.submerged(rectangle,2).area(),4,1e-8,"fully wet face");
        var normal=v(0,0,-1);var f=Fluid05.force(v(0,0,2),normal,3,1,1,.025);
        near(f.z(),6,1e-8,"upstream pressure");near(Fluid05.len(Fluid05.force(v(0,0,-2),normal,3,1,1,.025)),0,1e-8,"leeward pressure zero");
        var hull=new Physics04.Body(2,ZERO);
        hull.blocks.add(new Physics04.Block(1,ZERO,Physics04.Q.ID));
        check(Fluid05.geometry(hull).size()==12,"raw cell faces");
        hull.blocks.add(new Physics04.Block(1,v(1,0,0),Physics04.Q.ID));
        check(Fluid05.geometry(hull).size()==22,"internal shared faces omitted");
        var panel=Fluid05.geometry(part("Panel"));
        check(panel.size()>6,"wide panel subdivided");
        double broad=Fluid05.len(sum(loads(panel,v(0,0,-1),ZERO,1000)));
        double edge=Fluid05.len(sum(loads(panel,v(-1,0,0),ZERO,1000)));
        check(broad>5*edge,"broadside resistance exceeds edge-on resistance: "+broad+" / "+edge);
        check(loads(panel,ZERO,ZERO,1000).isEmpty(),"still water and stationary body");
        var rudder=Fluid05.geometry(part("Rudder"));
        var result=loads(rudder,v(0,0,-1),ZERO,1000);
        check(sum(result).z()>0&&torque(result).y()<0,"offset rudder produces steering torque");
        var spin=v(0,1,0);
        check(Physics04.dot(torque(loads(panel,ZERO,spin,1000)),spin)<0,"fluid resists rotation");
        double capped=0;for(var l:loads(panel,v(0,0,-100),ZERO,.0001))capped+=Fluid05.len(l.force());
        check(capped<=.0001*Scale06.cells(25.)+1e-10,"whole-body force budget");
        var wind=new Atmosphere05(79,36,5.5,90,1);
        var air=Fluid05.loads(panel,v(0,10,0),Physics04.Q.ID,v(0,10,0),ZERO,ZERO,wind,0,65536,0,1000,1./60);
        check(sum(air).z()>0,"wind pushes stationary panel");
        var sideways=Physics04.Q.rotation(v(0,1,0),Math.PI/2);
        var airEdge=Fluid05.loads(panel,v(0,10,0),sideways,v(0,10,0),ZERO,ZERO,wind,0,65536,0,1000,1./60);
        check(Fluid05.len(sum(air))>3*Fluid05.len(sum(airEdge)),"sail angle changes force");
        System.out.println("Fluid05: waterline, exposed faces, pressure, sail angle, rudder torque and force cap passed.");
    }
}
