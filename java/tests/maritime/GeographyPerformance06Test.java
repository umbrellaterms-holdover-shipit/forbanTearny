package maritime;

import java.util.*;
public final class GeographyPerformance06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void reference(MaritimeAge.World w,Geography06.Plan plan,StartupSurvey.Stats survey){
        int ox=(RegionGrid.col(w.region)%Geography06.SIDE)*MaritimeAge.W,oz=(RegionGrid.row(w.region)%Geography06.SIDE)*MaritimeAge.D;
        double unit=Scale06.METRES_PER_CELL,dy=unit*RhombicMesh.H;
        var candidates=new ArrayList<Geography06.Lobe>();var scores=new ArrayList<Double>();
        for(int z=0;z<MaritimeAge.D;z++)for(int x=0;x<MaritimeAge.W;x++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            Build03.cancelled(survey);
            // FCC odd layers shift horizontally by half a cell.
            for(int parity=0;parity<2;parity++){
                double gx=(ox+x+.5+parity*.5)*unit,gz=(oz+z+.5+parity*.5)*unit;
                candidates.clear();scores.clear();int low=MaritimeAge.H,high=0;
                for(var l:plan.lobes()){
                    double xx=(gx-l.x())/l.rx(),zz=(gz-l.z())/l.rz(),radial=xx*xx+zz*zz;
                    if(radial>1.3)continue;
                    candidates.add(l);scores.add(radial);
                    low=Math.min(low,Math.max(0,(int)Math.floor((l.y()-l.ry()*1.15)/dy+MaritimeAge.WATER)));
                    high=Math.max(high,Math.min(MaritimeAge.H,(int)Math.ceil((l.y()+l.ry()*1.15)/dy+MaritimeAge.WATER)));
                }
                for(int y=low+(Math.floorMod(parity-low,2));y<high;y+=2){
                    double gy=(y+.5-MaritimeAge.WATER)*dy;int winner=0;double best=0;
                    for(int j=0;j<candidates.size();j++){
                        var l=candidates.get(j);double yy=(gy-l.y())/l.ry();
                        double rough=.09*Math.sin(gx*.31+gz*.23+gy*.19+l.phase())+.055*Math.sin(gx*.83-gz*.47+gy*.31+l.phase()*2);
                        double strength=1-scores.get(j)-yy*yy+rough+l.bias();
                        if(strength>best){best=strength;winner=l.material();}
                    }
                    if(winner!=0&&!Geography06.voidAt(plan,gx,gy,gz))w.cells.set(MaritimeAge.idx(x,y,z),winner);
                }
            }
        }
    }

    public static void main(String[] args)throws Exception{
        var world=new MaritimeAge.World();var ids=new ArrayList<Integer>();
        for(int i=0;i<24;i++){byte[] bytes=new byte[257+i];new Random(31+i).nextBytes(bytes);ids.add(world.add(bytes,"fixture"+i));}
        var plan=Geography06.plan(world,ids);
        int center=Geography06.center(0);
        long oldNanos=0,newNanos=0;long solid=0;
        // Warm both paths before reporting an illustrative elapsed time.
        for(int region:new int[]{center,center+1,center-1,center+RegionGrid.WIDTH,center-RegionGrid.WIDTH,0}){
            var expected=new MaritimeAge.World(world);expected.region=region;
            var actual=new MaritimeAge.World(world);actual.region=region;
            long start=System.nanoTime();reference(expected,plan,null);oldNanos+=System.nanoTime()-start;
            start=System.nanoTime();Geography06.generate(actual,plan,null);newNanos+=System.nanoTime()-start;
            check(expected.cells.equals(actual.cells),"terrain changed in region "+region);
            solid+=actual.cells.count(v->true);
        }
        var source=new Cells06(48,512,48);source.set(0,1);source.set(1,2);source.set(source.length-1,3);
        var target=new Cells06(48,512,48);target.set(3,99);
        var page=source.pages[0];target.takeRemapped(source,new int[]{0,6,8,0});
        check(source.pageCount()==0&&target.pageCount()==1&&target.pages[0]==page,"consume pages without copying");
        check(target.get(0)==6&&target.get(1)==8&&target.get(3)==0&&target.get(target.length-1)==0,"remap and remove empty pages");
        var copy=target.copy();copy.set(0,22);check(target.get(0)==6,"independent bulk snapshot");
        System.out.printf(Locale.ROOT,"GeographyPerformance06: six identical regions, %,d solid cells, reference %.3fs, optimized %.3fs; page transfer passed.%n",solid,oldNanos/1e9,newNanos/1e9);
    }
}
