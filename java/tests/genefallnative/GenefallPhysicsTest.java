package genefallnative;

import capabilities.Genefall.*;
import java.util.List;

/** Run on the installed Jolt JNI runtime, with no graphics window. */
public final class GenefallPhysicsTest {
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void main(String[] args)throws Exception{
        GenefallPhysics.loadNative();
        V a=new V(0,0,0),b=new V(0,0,64),c=new V(64,0,64),d=new V(64,0,0);
        Chunk floor=new Chunk(new Key(0,0),List.of(new Face(a,b,c,0x657963),new Face(a,c,d,0x657963)));
        try(var p=new GenefallPhysics(new V(10,4,10),true)){
            p.terrain(floor);
            V eye=p.playerEye();
            for(int i=0;i<180;i++)eye=p.advance(1.0/60,0,0,false,true,false);
            check(p.grounded()&&Math.abs(eye.y()-GenefallPhysics.EYE)<.3,"gravity and floor contact");
            double x=eye.x();for(int i=0;i<60;i++)eye=p.advance(1.0/60,4.5,0,false,true,false);
            check(eye.x()>x+3,"grounded movement");
            double y=eye.y();for(int i=0;i<15;i++)eye=p.advance(1.0/60,0,0,i==0,true,false);
            check(eye.y()>y+.35,"jump");
        }
        try(var p=new GenefallPhysics(new V(10,4,10),false)){
            p.terrain(floor);
            int aId=p.bone(new V(10,3,10),new V(.4,.2,.2),400);
            int bId=p.bone(new V(11,3,10),new V(.4,.2,.2),400);
            var joint=p.hinge(aId,bId,new V(.5,0,0),new V(-.5,0,0),new V(0,0,1),new V(1,0,0),1.1);
            for(int i=0;i<180;i++)p.tick();
            check(p.pos(aId).y()>.05&&p.pos(aId).y()<1,"bone falls onto solid floor");
            check(Math.abs(joint.getCurrentAngle())<1.2,"hinge range");
            p.clearBones();check(p.bodies.isEmpty()&&p.hinges.isEmpty(),"cleanup");
        }
        System.out.println("GenefallPhysicsTest passed");
    }
}
