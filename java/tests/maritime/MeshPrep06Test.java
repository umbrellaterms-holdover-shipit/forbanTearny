package maritime;

import java.util.*;
import java.util.concurrent.*;

public final class MeshPrep06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static MeshPrep06.Snapshot snapshot(MaritimeAge.World w,boolean surface){
        return new MeshPrep06.Snapshot(w.region,0,16,0,w.rhombic,surface,w::get,w.materials::get);
    }
    public static void main(String[] args)throws Exception{
        var w=new MaritimeAge.World();w.rhombic=true;w.region=257;
        int a=w.add(new byte[]{3,21,11},"a"),b=w.add(new byte[]{9,74,6},"b");
        for(int y=14;y<20;y++)for(int z=4;z<9;z++)for(int x=4;x<9;x++)
            if((x+y+z)%7!=0)w.cells.set(MaritimeAge.idx(x,y,z),(x+y)%2==0?a:b);
        var expected=new RhombicMesh(w,0,16,0,16,32,16,w::get);
        var before=snapshot(w,true);Object owner=new Object();
        var stamp=new MeshPrep06.Stamp(owner,9,4);
        var worker=Executors.newSingleThreadExecutor();
        try{
            var release=new CountDownLatch(1);
            var job=worker.submit(()->{release.await();return MeshPrep06.prepare(before);});
            // Mutate and grow the live world before the worker sees its input.
            w.cells.clear();w.add(new byte[]{44,15,99},"new");
            release.countDown();var p=job.get(30,TimeUnit.SECONDS);
            check(p.mesh()!=null&&!p.mesh().triangles.isEmpty(),"snapshot survives live mutation");
            var old=new TreeMap<String,Integer>();var actual=new TreeMap<String,Integer>();
            RhombicMesh.collect(old,expected,0,0);RhombicMesh.collect(actual,p.mesh(),0,0);
            check(old.equals(actual),"same geometry as synchronous section");
            check(p.render().count()==p.mesh().triangles.size()*3,"vertex format");
            check(p.collision().isDirect()&&p.collision().remaining()==p.mesh().triangles.size()*9,"native collision buffer");
            int i=0;for(var tri:p.mesh().triangles)for(var point:new MaritimeAge.V[]{tri.a(),tri.b(),tri.c()}){
                check(p.render().attribute(i,0)==p.collision().get(i*3)&&p.render().attribute(i,1)==p.collision().get(i*3+1)&&p.render().attribute(i,2)==p.collision().get(i*3+2),"identical visual and collision positions");
                check(p.render().attribute(i,0)==(float)point.x(),"vertex position");i++;
            }
            var raw=MeshPrep06.pack(p.mesh().triangles,p.mesh().normals,before::picked,
                new MaritimeAge.V(-RegionGrid.x(before.region),0,-RegionGrid.z(before.region)),false);
            Render06Test.same(raw,p.render());
            System.out.println("Actual mesh buffer: "+(raw.length*4L)+" -> "+p.render().bytes()+" bytes");
            check(p.picking()!=null,"worker prepares BVH");
            check(!p.acoustic().isEmpty()&&p.acoustic().equals(WindScene05.samples(p.mesh().triangles,before::audible)),
                "worker prepares acoustic samples from immutable material IDs");
            var random=new Random(614);
            for(int j=0;j<200;j++){
                var ray=new Ray06.Ray(random.nextDouble()*16,28,random.nextDouble()*16,0,-1,0);
                Ray06Test.compare(p.picking(),ray,48);
            }
            check(stamp.current(owner,4)&&!stamp.current(owner,5)&&!stamp.current(new Object(),4),"reject old revision and replaced tile");
            var empty=MeshPrep06.prepare(snapshot(w,false));
            check(empty.mesh()==null&&empty.render().count()==0&&empty.collision()==null&&empty.picking()==null&&empty.acoustic().isEmpty(),"empty result has no native buffers");
            check(MeshPrep06.prepare(snapshot(w,true)).mesh()==null,"cleared section has no geometry");
            System.out.println("MeshPrep06 snapshot, worker, revision, geometry and buffer checks passed ("+p.mesh().triangles.size()+" triangles).");
        }finally{worker.shutdownNow();}
    }
}
