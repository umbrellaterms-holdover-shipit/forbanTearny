package maritime;

import java.io.*;
import java.util.*;

/** Geological provinces span many streaming regions. Genome-driven growth
 * fields compete in 3D; connected void fields inhibit their growth. */
final class Geography06 {
    static final int SIDE=8, PROVINCES_PER_ROW=RegionGrid.WIDTH/SIDE;
    static final double SIZE=SIDE*MaritimeAge.W*Scale06.METRES_PER_CELL;
    static int province(int region){return RegionGrid.row(region)/SIDE*PROVINCES_PER_ROW+RegionGrid.col(region)/SIDE;}
    static int center(int province){return (province/PROVINCES_PER_ROW*SIDE+SIDE/2)*RegionGrid.WIDTH+province%PROVINCES_PER_ROW*SIDE+SIDE/2;}
    static int regionCount(int groups){return Math.multiplyExact((groups+PROVINCES_PER_ROW-1)/PROVINCES_PER_ROW,SIDE*RegionGrid.WIDTH);}
    record Lobe(int material,double x,double y,double z,double rx,double ry,double rz,double bias,double phase){}
    record Cave(double y,double z,double radius,double phase,double slope){}
    record Plan(List<Lobe> lobes,List<Cave> caves){}
    static double draw(Genome.Keflex k,String hash,int offset)throws IOException{
        // Actual source bits drive the field; digest-derived variation avoids
        // identical axes for short, empty or constant cyclic byte streams.
        return (k.random()*.75+Surface06.trait(hash,offset)*.25);
    }
    static Plan plan(MaritimeAge.World w,List<Integer> ids)throws IOException{
        var lobes=new ArrayList<Lobe>();var caves=new ArrayList<Cave>();double middle=SIZE/2;
        for(int j=0;j<ids.size();j++){
            int id=ids.get(j);var g=w.materials.get(id).genome;var t=g.traits;
            try(var k=new Genome.Keflex(g,0)){
                double a=draw(k,g.hash,0),b=draw(k,g.hash,4),c=draw(k,g.hash,8),d=draw(k,g.hash,12),
                    e=draw(k,g.hash,16),f=draw(k,g.hash,20),p=draw(k,g.hash,24);
                double x=middle+(a-.5)*36,z=middle+(b-.5)*36;
                if(j==0){x=middle+(a-.5)*10;z=middle+(b-.5)*10;}
                double rx=10+15*c,rz=10+15*d,ry=12+24*e;
                double y=1+12*f;
                if(j==0){rx=18+9*c;rz=18+9*d;ry=32+12*e;y=9;}
                lobes.add(new Lobe(id,x,y,z,rx,ry,rz,.10+.18*t.spread(),p*6.2831853));
                // Deep deposits can extend to the seabed without forcing
                // every province tile to be land.
                if(j%4==0)lobes.add(new Lobe(id,x,-15,z,rx*.83,18+10*f,rz*.83,.09,p*6.28));
                if(j<3)caves.add(new Cave(1+8*c,middle+(b-.5)*15,1.8+1.5*d,p*6.28,(a-.5)*.16));
            }
        }
        return new Plan(List.copyOf(lobes),List.copyOf(caves));
    }
    static boolean voidAt(Plan p,double x,double y,double z){
        for(var c:p.caves){
            double dx=x-SIZE/2,cy=c.y+3*Math.sin(dx*.12+c.phase)+c.slope*dx,
                cz=c.z+5*Math.sin(dx*.085+c.phase);
            double dy=y-cy,dz=z-cz;
            if(dy*dy+dz*dz<c.radius*c.radius)return true;
            // Intersecting transverse branches create roofed networks.
            double bx=SIZE/2+7*Math.sin((z-SIZE/2)*.11+c.phase);
            double by=c.y+2*Math.cos((z-SIZE/2)*.14+c.phase);
            if((x-bx)*(x-bx)+(y-by)*(y-by)<c.radius*c.radius*.72)return true;
        }return false;
    }
    static void generate(MaritimeAge.World w,Plan plan,StartupSurvey.Stats survey){
        int ox=(RegionGrid.col(w.region)%SIDE)*MaritimeAge.W,oz=(RegionGrid.row(w.region)%SIDE)*MaritimeAge.D;
        double unit=Scale06.METRES_PER_CELL,dy=unit*RhombicMesh.H;
        Lobe[] lobes=plan.lobes.toArray(Lobe[]::new);
        Cave[] caves=plan.caves.toArray(Cave[]::new);
        int n=lobes.length,h=MaritimeAge.H;
        int[] bottom=new int[n],top=new int[n],candidate=new int[n];
        double[] gy=new double[h],radial=new double[n];
        double[][] heightCost=new double[n][h];
        for(int y=0;y<h;y++)gy[y]=(y+.5-MaritimeAge.WATER)*dy;
        for(int j=0;j<n;j++){
            var l=lobes[j];
            bottom[j]=Math.max(0,(int)Math.floor((l.y-l.ry*1.15)/dy+MaritimeAge.WATER));
            top[j]=Math.min(h,(int)Math.ceil((l.y+l.ry*1.15)/dy+MaritimeAge.WATER));
            for(int y=0;y<h;y++){double yy=(gy[y]-l.y)/l.ry;heightCost[j][y]=yy*yy;}
        }
        // Cave geometry depends on the horizontal column, not the layer.
        double[] cy=new double[caves.length],cz2=cy.clone(),by=cy.clone(),bx2=cy.clone(),r2=cy.clone();
        for(int j=0;j<caves.length;j++)r2[j]=caves[j].radius*caves[j].radius;
        for(int z=0;z<MaritimeAge.D;z++)for(int x=0;x<MaritimeAge.W;x++){
            Build03.cancelled(survey);
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            for(int parity=0;parity<2;parity++){
                double gx=(ox+x+.5+parity*.5)*unit,gz=(oz+z+.5+parity*.5)*unit;
                int count=0,low=h,high=0;
                double a=gx*.31+gz*.23,b=gx*.83-gz*.47;
                for(int j=0;j<n;j++){
                    var l=lobes[j];double xx=(gx-l.x)/l.rx,zz=(gz-l.z)/l.rz,score=xx*xx+zz*zz;
                    if(score>1.3)continue;
                    candidate[count++]=j;radial[j]=score;
                    low=Math.min(low,bottom[j]);high=Math.max(high,top[j]);
                }
                if(count==0)continue;
                for(int j=0;j<caves.length;j++){
                    var c=caves[j];double dx=gx-SIZE/2;
                    cy[j]=c.y+3*Math.sin(dx*.12+c.phase)+c.slope*dx;
                    double cz=c.z+5*Math.sin(dx*.085+c.phase),dz=gz-cz;
                    cz2[j]=dz*dz;
                    double bx=SIZE/2+7*Math.sin((gz-SIZE/2)*.11+c.phase);
                    by[j]=c.y+2*Math.cos((gz-SIZE/2)*.14+c.phase);
                    bx2[j]=(gx-bx)*(gx-bx);
                }
                layers:for(int y=low+Math.floorMod(parity-low,2);y<high;y+=2){
                    // A void suppresses every possible material; skip competition.
                    for(int j=0;j<caves.length;j++){
                        double v=gy[y]-cy[j],u=gy[y]-by[j];
                        if(v*v+cz2[j]<r2[j]||bx2[j]+u*u<r2[j]*.72)continue layers;
                    }
                    int winner=0;double best=0;
                    for(int k=0;k<count;k++){
                        int j=candidate[k];var l=lobes[j];
                        double base=1-radial[j]-heightCost[j][y];
                        // Both sine terms together can contribute at most .145.
                        // Leave a conservative margin for floating-point rounding.
                        if(base+.145+l.bias<best-1e-12)continue;
                        double rough=.09*Math.sin(a+gy[y]*.19+l.phase)+.055*Math.sin(b+gy[y]*.31+l.phase*2);
                        double strength=base+rough+l.bias;
                        if(strength>best){best=strength;winner=l.material;}
                    }
                    if(winner!=0)w.cells.set(MaritimeAge.idx(x,y,z),winner);
                }
            }
        }
    }
    private Geography06(){}
}
