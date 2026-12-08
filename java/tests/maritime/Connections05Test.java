package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class Connections05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static final Physics04.Ground SEA=Part05Test.SEA;
    static MaritimeAge.V v(double x,double y,double z){return Physics04.v(x,y,z);}
    static long uid(Physics04.Body b){return b.blocks.get(0).uid();}
    static void near(MaritimeAge.V a,MaritimeAge.V b,String why){check(Physics04.length(Physics04.sub(a,b))<1e-7,why);}
    public static void main(String[] args)throws Exception{
        check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null,"isolated test data");
        var w=new MaritimeAge.World();int m=w.add(new byte[]{1},"a");
        var p=new Physics04(w);
        var a=p.place(m,v(0,10,0),Physics04.Q.ID,SEA);
        var b=p.place(m,v(1,10,0),Physics04.Q.ID,SEA);
        long aId=uid(a),bId=uid(b);
        p.bind(a,b,SEA);
        check(p.connections.bonded(aId,bId)&&a.blocks.get(1).uid()==bId,"stable identities after merge/recenter");
        var c=p.place(m,v(2,10,0),Physics04.Q.ID,SEA);long cId=uid(c);
        p.bind(a,c,SEA);
        check(p.connections.bonded(bId,cId)&&!p.connections.bonded(aId,cId),"explicit contact edges");
        var d=p.place(m,v(6,10,0),Physics04.Q.ID,SEA);long dId=uid(d);
        p.connections.hinge(new Connections05.Hinge(cId,dId,v(0,0,0),v(0,0,0),v(0,1,0),v(0,1,0),.25),p.owners());
        check(p.machine(a).size()==2&&p.machine(d).size()==2,"bidirectional machine traversal");
        var offset=Physics04.sub(d.pos,a.pos);
        var startA=a.pos;var startD=d.pos;
        p.grab(a);check(a.state==Physics04.HELD&&d.state==Physics04.HELD,"grab both bodies");
        p.follow(v(12,20,0));near(Physics04.sub(d.pos,a.pos),offset,"keep relative poses");
        Path file=Files.createTempFile("connections05",".save");
        try{
            p.write(file,v(0,0,0),0,0);
            var restored=new Physics04(w);restored.read(file);
            near(restored.bodies.get(a.id).pos,startA,"save held root at original pose");
            near(restored.bodies.get(d.id).pos,startD,"save held partner at original pose");
            check(restored.connections.rigid.equals(p.connections.rigid)&&restored.connections.hinges.equals(p.connections.hinges),"graph save roundtrip");
            check(restored.nextPartId>Math.max(cId,dId),"placed IDs not reused");
            var blocked=new Physics04.Ground(){
                public boolean ready(MaritimeAge.V point){return point.x()<14;}
                public boolean occupied(MaritimeAge.V point){return false;}
            };
            boolean refused=false;try{p.release(false,blocked);}catch(IllegalStateException ex){refused=true;}
            check(refused&&a.state==Physics04.HELD&&d.state==Physics04.HELD,"all-or-nothing release");
            p.release(false,SEA);check(a.state==Physics04.FROZEN&&d.state==Physics04.FROZEN,"freeze whole machine");
            check(p.readyBodies(blocked).isEmpty(),"one unavailable body suspends whole machine");
            check(p.readyBodies(SEA).size()==2,"resume entire machine");
            int bridge=-1;for(int i=0;i<a.blocks.size();i++)if(a.blocks.get(i).uid()==bId)bridge=i;
            p.remove(a,bridge);
            check(p.bodies.size()==3&&!p.connections.bonded(aId,bId),"remove bridge splits rigid graph");
            var cOwner=p.owners().get(cId);check(cOwner!=a&&p.machine(cOwner).contains(d)&&!p.machine(a).contains(d),"hinge follows its stable part through split");
            p.remove(cOwner,0);check(p.connections.hinges.isEmpty()&&p.machine(d).size()==1,"remove endpoint disconnects joint");
            // Legacy MA05 saves can contain formerly bonded bodies with gaps.
            try(var out=new DataOutputStream(Files.newOutputStream(file))){
                out.writeInt(0x4d415035);Physics04.writeV(out,v(0,0,0));out.writeFloat(0);out.writeFloat(0);out.writeLong(2);out.writeInt(1);
                out.writeLong(1);out.writeInt(Physics04.FROZEN);Physics04.writeV(out,v(0,10,0));Physics04.writeQ(out,Physics04.Q.ID);
                Physics04.writeV(out,v(0,0,0));Physics04.writeV(out,v(0,0,0));out.writeInt(2);
                for(int i=0;i<2;i++){out.writeInt(m);Physics04.writeV(out,v(i*3,0,0));Physics04.writeQ(out,Physics04.Q.ID);out.writeInt(0);}
            }
            var legacy=new Physics04(w);legacy.read(file);
            var old=legacy.bodies.get(1L);check(old.blocks.size()==2&&legacy.connections.rigid.size()==1,"migrate old compound without splitting it");
            near(old.center(old.blocks.get(1)),v(3,10,0),"legacy pose unchanged");
        }finally{Files.deleteIfExists(file);}
        System.out.println("Connections05: persistent bonds, machine grab/freeze, streaming readiness, splits and migration passed.");
    }
}
