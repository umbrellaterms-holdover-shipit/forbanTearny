package maritime;

import java.util.*;

/** Region look-ahead for nearby assemblies. No generation or native calls. */
final class Sailing05 {
    static final double NEAR=Scale06.cells(28.), LOOK_AHEAD=4, MARGIN=Scale06.cells(8.);
    static final int EXTRA_LIMIT=24;
    record Bounds(double minX,double minZ,double maxX,double maxZ){
        Bounds expand(double margin){return new Bounds(minX-margin,minZ-margin,maxX+margin,maxZ+margin);}
        Bounds swept(double dx,double dz){return new Bounds(minX+Math.min(0,dx),minZ+Math.min(0,dz),maxX+Math.max(0,dx),maxZ+Math.max(0,dz));}
        boolean near(double x,double z,double distance){
            double dx=Math.max(0,Math.max(minX-x,x-maxX)),dz=Math.max(0,Math.max(minZ-z,z-maxZ));
            return dx*dx+dz*dz<=distance*distance;
        }
    }
    record LocalBox(int revision,MaritimeAge.V min,MaritimeAge.V max){}
    static final Map<Physics04.Body,LocalBox> localCache=new WeakHashMap<>();
    static LocalBox local(Physics04.Body b){
        var prior=localCache.get(b);if(prior!=null&&prior.revision==b.revision)return prior;
        double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY};
        double[] hi={-Double.POSITIVE_INFINITY,-Double.POSITIVE_INFINITY,-Double.POSITIVE_INFINITY};
        for(var block:b.blocks){
            var q=block.orientation();
            if(block.shaped()){
                for(var box:Part05.boxes(block.part())){
                    var placed=Part05.pose(box,block.local(),q);var p=placed.center();
                    double[] at={p.x(),p.y(),p.z()};
                    for(int i=0;i<3;i++){double r=placed.support(Part05.AXES.get(i));lo[i]=Math.min(lo[i],at[i]-r);hi[i]=Math.max(hi[i],at[i]+r);}
                }
            }else for(var vertex:Physics04.RAW_VERTICES){
                var p=block.local().add(q.turn(vertex));double[] at={p.x(),p.y(),p.z()};
                for(int i=0;i<3;i++){lo[i]=Math.min(lo[i],at[i]);hi[i]=Math.max(hi[i],at[i]);}
            }
        }
        if(b.blocks.isEmpty()){Arrays.fill(lo,0);Arrays.fill(hi,0);}
        var result=new LocalBox(b.revision,Physics04.v(lo[0],lo[1],lo[2]),Physics04.v(hi[0],hi[1],hi[2]));localCache.put(b,result);return result;
    }
    static Bounds bounds(Physics04.Body b){
        var box=local(b);double minX=Double.POSITIVE_INFINITY,minZ=minX,maxX=-minX,maxZ=-minX;
        for(int i=0;i<8;i++){
            var p=b.point(Physics04.v((i&1)==0?box.min.x():box.max.x(),(i&2)==0?box.min.y():box.max.y(),(i&4)==0?box.min.z():box.max.z()));
            minX=Math.min(minX,p.x());maxX=Math.max(maxX,p.x());minZ=Math.min(minZ,p.z());maxZ=Math.max(maxZ,p.z());
        }
        return new Bounds(minX,minZ,maxX,maxZ);
    }
    static List<Integer> regions(Bounds b,int count){
        int x0=Math.max(0,(int)Math.floor(b.minX/MaritimeAge.W)),x1=Math.min(RegionGrid.WIDTH-1,(int)Math.floor(b.maxX/MaritimeAge.W));
        int z0=Math.max(0,(int)Math.floor(b.minZ/MaritimeAge.D)),z1=Math.min((count-1)/RegionGrid.WIDTH,(int)Math.floor(b.maxZ/MaritimeAge.D));
        var out=new ArrayList<Integer>();
        for(int z=z0;z<=z1;z++)for(int x=x0;x<=x1;x++){int id=z*RegionGrid.WIDTH+x;if(id<count)out.add(id);}
        return out;
    }
    static List<Integer> wanted(RegionGrid grid,Physics04 model,double x,double z){
        return wanted(grid,model,x,z,0,0);
    }
    static List<Integer> wanted(RegionGrid grid,Physics04 model,double x,double z,double dx,double dz){
        var base=grid.wanted(x,z,dx,dz);var out=new LinkedHashSet<Integer>();
        int center=grid.center(x,z);out.add(center);
        var extra=new HashSet<Integer>();var visited=new HashSet<Long>();
        for(var root:model.bodies.values()){
            if(visited.contains(root.id))continue;
            // Quick reject before exact bounds; remote machines do not pin regions.
            double radius=root.radius()+NEAR;
            if(Math.hypot(root.pos.x()-x,root.pos.z()-z)>radius)continue;
            if(!bounds(root).near(x,z,NEAR))continue;
            for(var body:model.machine(root)){
                visited.add(body.id);
                var b=bounds(body);
                double driftX=body.state==Physics04.DYNAMIC?Math.max(Scale06.cells(-96.),Math.min(Scale06.cells(96.),body.velocity.x()*LOOK_AHEAD)):0;
                double driftZ=body.state==Physics04.DYNAMIC?Math.max(Scale06.cells(-96.),Math.min(Scale06.cells(96.),body.velocity.z()*LOOK_AHEAD)):0;
                extra.addAll(regions(b.swept(driftX,driftZ).expand(MARGIN),grid.count));
            }
        }
        extra.remove(center);
        var sorted=new ArrayList<>(extra);
        sorted.sort(Comparator.<Integer>comparingDouble(id->Math.hypot(RegionGrid.x(id)+MaritimeAge.W*.5-x,RegionGrid.z(id)+MaritimeAge.D*.5-z)).thenComparingInt(id->id));
        // Player neighborhood stays requested; nearby ship look-ahead has
        // priority over distant radius-only neighbors.
        for(int i=0;i<Math.min(EXTRA_LIMIT,sorted.size());i++)out.add(sorted.get(i));
        out.addAll(base);return new ArrayList<>(out);
    }
}
