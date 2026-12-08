package maritime;

import java.util.*;
import java.util.concurrent.*;

public final class WindAnalysis06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static MaritimeAge.V v(double x,double y,double z){return new MaritimeAge.V(x,y,z);}
    static void near(double a,double b,String why){check(Math.abs(a-b)<1e-10,why);}
    static List<WindScene05.Mix> await(WindAnalysis06 w)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(w.busy()&&System.nanoTime()<deadline){
            var result=w.poll();if(result!=null)return result;
            Thread.sleep(1);
        }
        check(!w.busy(),"analysis completed");return null;
    }
    public static void main(String[] args)throws Exception{
        near(Scale06.metres(WindScene05.BIN),2,"physical bin");
        var tris=new ArrayList<MaritimeAge.Tri>();
        for(int x=0;x<32;x++)for(int z=0;z<32;z++){
            tris.add(new MaritimeAge.Tri(v(x,4,z),v(x,4,z+1),v(x+1,4,z),0,1));
            tris.add(new MaritimeAge.Tri(v(x+1,4,z),v(x,4,z+1),v(x+1,4,z+1),0,1));
        }
        var samples=WindScene05.samples(tris,k->7);
        check(samples.size()==16,"2m bins on 8m square");
        near(samples.stream().mapToDouble(WindScene05.Sample::area).sum(),1024,"area conserved");
        var separated=WindScene05.samples(List.of(tris.get(0),tris.get(1)),k->7);
        check(separated.size()==1&&separated.get(0).material()==7,"material aggregate");
        var air=new Atmosphere05();
        var eye=v(0,12,0);var right=v(1,0,0);var offset=v(0,8,0);
        var mutable=new ArrayList<>(samples);
        var groups=new ArrayList<WindAnalysis06.Group>();
        groups.add(WindAnalysis06.Group.stationary(mutable,offset));
        var movingSamples=List.of(new WindScene05.Sample(v(1,0,0),v(-1,0,0),8,8));
        var pose=v(-5,12,0);var rotation=new Physics04.Q(0,Math.sqrt(.5),0,Math.sqrt(.5));
        var velocity=v(1,0,2);var angular=v(0,.2,0);
        groups.add(new WindAnalysis06.Group(movingSamples,pose,rotation,velocity,angular));
        var snapshot=new WindAnalysis06.Snapshot(eye,right,air,2,0,groups);
        var expected=new WindScene05(eye,right,air,2,0);
        expected.stationary(samples,offset);
        expected.moving(movingSamples,pose,rotation,velocity,angular);
        var mix=expected.mix(1);check(mix.size()==2,"stationary and moving materials");
        mutable.clear();groups.clear();
        try(var worker=new WindAnalysis06()){
            check(worker.submit(snapshot),"submit");
            check(!worker.submit(snapshot),"bounded outstanding work");
            check(mix.equals(await(worker)),"immutable snapshot and synchronous-equivalent weighting");
            check(worker.submit(snapshot),"next analysis");worker.invalidate();
            check(await(worker)==null,"discard pre-mute result");
            check(worker.submit(snapshot)&&mix.equals(await(worker)),"resume fresh analysis");
        }
        var submerged=new WindAnalysis06.Snapshot(eye,right,air,2,100,snapshot.groups());
        check(WindAnalysis06.analyze(submerged).isEmpty(),"submerged sources silent");
        System.out.println("WindAnalysis06: 2048 triangles -> "+samples.size()+" samples; area, pose snapshot, weighting, bounded jobs and mute/resume passed.");
    }
}
