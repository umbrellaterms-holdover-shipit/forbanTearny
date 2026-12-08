package maritime;

import java.util.*;

/** Equal-volume rhombic dodecahedral cells: Voronoi cells of an FCC lattice. */
final class RhombicMesh {
    static final double H = Math.sqrt(.5);
    static final int STRIDE=16, CROP=12;
    // Four horizontal neighbors, four above, four below.
    static final int[] DX={-1,1,0,0,-1,0,-1,0,-1,0,-1,0};
    static final int[] DZ={0,0,-1,1,-1,-1,0,0,-1,-1,0,0};
    static final int[] DY={0,0,0,0,1,1,1,1,-1,-1,-1,-1};
    static final MaritimeAge.V[][] FACES=faces();
    final ArrayList<MaritimeAge.Tri> triangles=new ArrayList<>();
    final IdentityHashMap<MaritimeAge.V,MaritimeAge.V> normals=new IdentityHashMap<>();
    static int key(int i,int face){return (i+1)*STRIDE+face;}
    static int cell(int key){return key/STRIDE-1;}
    static int face(int key){return key%STRIDE;}
    static boolean upper(int face){return face>=4&&face<8;}
    static MaritimeAge.V center(int i){
        int y=MaritimeAge.y(i);double shift=(y&1)*.5;
        return new MaritimeAge.V(MaritimeAge.x(i)+.5+shift,(y+.5)*H,MaritimeAge.z(i)+.5+shift);
    }
    static int neighbor(int i,int face){
        int y=MaritimeAge.y(i),shift=DY[face]==0?0:y&1;
        int x=MaritimeAge.x(i)+DX[face]+shift,z=MaritimeAge.z(i)+DZ[face]+shift;
        y+=DY[face];
        return MaritimeAge.inside(x,y,z)?MaritimeAge.idx(x,y,z):-1;
    }
    static MaritimeAge.V normal(int face){
        return new MaritimeAge.V(DX[face]+(DY[face]==0?0:.5),DY[face]*H,DZ[face]+(DY[face]==0?0:.5));
    }
    static double dot(MaritimeAge.V a,MaritimeAge.V b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    static MaritimeAge.V cross(MaritimeAge.V a,MaritimeAge.V b){
        return new MaritimeAge.V(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());
    }
    static MaritimeAge.V transform(double a,double b,double c){return new MaritimeAge.V((a+c)/2,b*H,(a-c)/2);}
    static MaritimeAge.V[][] faces(){
        ArrayList<MaritimeAge.V> vertices=new ArrayList<>();
        for(int s:new int[]{-1,1}){
            vertices.add(transform(s,0,0));vertices.add(transform(0,s,0));vertices.add(transform(0,0,s));
        }
        for(int a:new int[]{-1,1})for(int b:new int[]{-1,1})for(int c:new int[]{-1,1})
            vertices.add(transform(a*.5,b*.5,c*.5));
        MaritimeAge.V[][] result=new MaritimeAge.V[12][];
        for(int f=0;f<12;f++){
            var n=normal(f);
            var u=cross(n,Math.abs(n.y())>.9?new MaritimeAge.V(1,0,0):new MaritimeAge.V(0,1,0));
            var v=cross(n,u);
            var points=new ArrayList<MaritimeAge.V>();
            for(var p:vertices)if(Math.abs(dot(n,p)-.5)<1e-9)points.add(p);
            if(points.size()!=4)throw new AssertionError("Rhombus face "+f);
            points.sort(Comparator.comparingDouble(p->Math.atan2(dot(p,v),dot(p,u))));
            result[f]=points.toArray(MaritimeAge.V[]::new);
        }
        return result;
    }
    static MaritimeAge.V point(MaritimeAge.V center,MaritimeAge.V v,double scale){
        return new MaritimeAge.V(center.x()+v.x()*scale,center.y()+v.y()*scale,center.z()+v.z()*scale);
    }
    static void face(List<MaritimeAge.Tri> out,MaritimeAge.V center,int f,double scale,int color,int pick){
        var p=FACES[f];var n=normal(f);
        int lit=MaritimeAge.shade(color,.74+.26*(-.4*n.x()+.85*n.y()+.34*n.z()));
        var a=point(center,p[0],scale);var b=point(center,p[1],scale);
        var c=point(center,p[2],scale);var d=point(center,p[3],scale);
        out.add(new MaritimeAge.Tri(a,b,c,lit,pick));out.add(new MaritimeAge.Tri(a,c,d,lit,pick));
    }
    static void solid(List<MaritimeAge.Tri> out,MaritimeAge.V center,double scale,int color,int pick){
        for(int f=0;f<12;f++)face(out,center,f,scale,color,pick);
    }
    // Generalized Surface Nets: the FCC Voronoi vertices identify the dual
    // tetrahedra and octahedra. Each crossing contributes its edge midpoint
    // to all four incident dual cells. Their averages are shared mesh vertices.
    record Corner(int x,int y,int z) {}
    static Corner corner(MaritimeAge.V p){
        return new Corner((int)Math.round(p.x()*4),(int)Math.round(p.y()/H*2),(int)Math.round(p.z()*4));
    }
    record Site(int x,int y,int z) {
        static Site at(MaritimeAge.V p){return new Site((int)Math.round(p.x()*2),(int)Math.round(p.y()/H-.5),(int)Math.round(p.z()*2));}
        boolean adjacent(Site b){int dx=x-b.x,dy=y-b.y,dz=z-b.z;return dx*dx+2*dy*dy+dz*dz==4;}
    }
    record Edge(Site solid,Site empty,MaritimeAge.V midpoint,int cell) {
        boolean connected(Edge b){
            return solid.equals(b.solid)&&empty.adjacent(b.empty)||empty.equals(b.empty)&&solid.adjacent(b.solid);
        }
    }
    // A dual octahedron can contain two disconnected surface patches (e.g.
    // the two sides of a one-cell-thick floor). Do not weld them together.
    static final class NetVertex {
        final ArrayList<Edge> edges=new ArrayList<>();
        final HashMap<Edge,MaritimeAge.V> positions=new HashMap<>();
        void resolve(Corner corner,java.util.function.IntFunction<MaritimeAge.Material> material,boolean express){
            Set<Edge> seen=new HashSet<>();
            for(Edge start:edges){
                if(!seen.add(start))continue;
                ArrayList<Edge> group=new ArrayList<>();group.add(start);
                double x=0,y=0,z=0,nx=0,ny=0,nz=0,smooth=0,plane=0;
                for(int i=0;i<group.size();i++){
                    Edge e=group.get(i);x+=e.midpoint.x();y+=e.midpoint.y();z+=e.midpoint.z();
                    if(express){
                        var traits=material.apply(e.cell()).genome.traits;
                        smooth+=traits.smooth();plane+=traits.plane();
                        nx+=(e.empty.x()-e.solid.x())*.5;ny+=(e.empty.y()-e.solid.y())*H;nz+=(e.empty.z()-e.solid.z())*.5;
                    }
                    for(Edge b:edges)if(!seen.contains(b)&&e.connected(b)){seen.add(b);group.add(b);}
                }
                int n=group.size();var p=new MaritimeAge.V(x/n,y/n,z/n);
                if(express){
                    double[] v=Surface06.vertex(corner.x()/4.,corner.y()*H/2.,corner.z()/4.,p.x(),p.y(),p.z(),nx,ny,nz,smooth/n,plane/n);
                    p=new MaritimeAge.V(v[0],v[1],v[2]);
                }
                for(Edge e:group)positions.put(e,p);
            }
        }
    }
    record Crossing(int cell,int face,Corner[] corners,Edge edge) {}
    static MaritimeAge.V subtract(MaritimeAge.V a,MaritimeAge.V b){
        return new MaritimeAge.V(a.x()-b.x(),a.y()-b.y(),a.z()-b.z());
    }
    void netTriangle(MaritimeAge.V a,MaritimeAge.V b,MaritimeAge.V c,int color,int cell,int f){
        var n=cross(subtract(b,a),subtract(c,a));double length=Math.sqrt(dot(n,n));
        if(length<1e-12)return;
        if(dot(n,normal(f))<0){var t=b;b=c;c=t;length=-length;}
        int lit=MaritimeAge.shade(color,.74+.26*(-.4*n.x()+.85*n.y()+.34*n.z())/length);
        triangles.add(new MaritimeAge.Tri(a,b,c,lit,key(cell,f)));
    }
    RhombicMesh(MaritimeAge.World w){this(w,0,0,MaritimeAge.W,MaritimeAge.D);}
    // Cell coordinates are relative to the output region, including negative
    // and beyond-edge halo coordinates. The caller may supply loaded neighbors.
    @FunctionalInterface interface Cells{int get(int x,int y,int z);}
    static final int HALO=3;
    RhombicMesh(MaritimeAge.World w,int x0,int z0,int x1,int z1){
        this(w,x0,z0,x1,z1,(x,y,z)->MaritimeAge.inside(x,y,z)?w.get(x,y,z):0,w.cells.boundsY(x0-HALO,z0-HALO,x1+HALO,z1+HALO));
    }
    RhombicMesh(MaritimeAge.World w,int x0,int z0,int x1,int z1,Cells cells){
        this(w,x0,z0,x1,z1,cells,new int[]{0,MaritimeAge.H});
    }
    RhombicMesh(MaritimeAge.World w,int x0,int z0,int x1,int z1,Cells cells,int[] vertical){
        this(w,x0,0,z0,x1,MaritimeAge.H,z1,cells,vertical);
    }
    // Emit only this section; neighboring cells contribute to shared vertices
    // and normals through the same three-cell halo on every axis.
    RhombicMesh(MaritimeAge.World w,int x0,int y0,int z0,int x1,int y1,int z1,Cells cells){
        this(w,x0,y0,z0,x1,y1,z1,cells,new int[]{Math.max(0,y0-HALO),Math.min(MaritimeAge.H,y1+HALO)});
    }
    private RhombicMesh(MaritimeAge.World w,int x0,int y0,int z0,int x1,int y1,int z1,Cells cells,int[] vertical){
        this(x0,y0,z0,x1,y1,z1,cells,vertical,w.materials::get,w.rhombic);
    }
    RhombicMesh(int x0,int y0,int z0,int x1,int y1,int z1,Cells cells,java.util.function.IntFunction<MaritimeAge.Material> materials,boolean smooth){
        this(x0,y0,z0,x1,y1,z1,cells,new int[]{Math.max(0,y0-HALO),Math.min(MaritimeAge.H,y1+HALO)},materials,smooth);
    }
    private RhombicMesh(int x0,int y0,int z0,int x1,int y1,int z1,Cells cells,int[] vertical,java.util.function.IntFunction<MaritimeAge.Material> materials,boolean smooth){
        Map<Corner,NetVertex> vertices=new HashMap<>();
        List<Crossing> crossings=new ArrayList<>();
        Map<Integer,Integer> crossingMaterials=new HashMap<>();
        int length=MaritimeAge.W*MaritimeAge.H*MaritimeAge.D,nextHalo=length;
        // Include other regions in the very same halo used between render chunks.
        // Halo indices never appear in emitted triangles or picking.
        for(int y=vertical[0];y<vertical[1];y++)for(int z=z0-HALO;z<z1+HALO;z++)
            for(int x=x0-HALO;x<x1+HALO;x++){
            if(x==x0-HALO&&Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            int id=cells.get(x,y,z);if(id==0)continue;
            boolean local=MaritimeAge.inside(x,y,z);
            int i=local?MaritimeAge.idx(x,y,z):nextHalo++;

            double shift=(y&1)*.5;
            var center=new MaritimeAge.V(x+.5+shift,(y+.5)*H,z+.5+shift);
            for(int f=0;f<12;f++){
                int parity=DY[f]==0?0:y&1,ny=y+DY[f];
                if(ny>=0&&ny<MaritimeAge.H&&cells.get(x+DX[f]+parity,ny,z+DZ[f]+parity)!=0)continue;
                crossingMaterials.put(i,id);
                var midpoint=point(center,normal(f),.5);
                Edge edge=new Edge(Site.at(center),Site.at(point(center,normal(f),1)),midpoint,i);
                Corner[] corners=new Corner[4];
                for(int k=0;k<4;k++){
                    Corner key=corner(point(center,FACES[f][k],1));corners[k]=key;
                    vertices.computeIfAbsent(key,unused->new NetVertex()).edges.add(edge);
                }
                crossings.add(new Crossing(i,f,corners,edge));
            }
        }
        finish(vertices,crossings,i->materials.apply(crossingMaterials.get(i)),
            i->{if(i>=length)return false;int x=MaritimeAge.x(i),y=MaritimeAge.y(i),z=MaritimeAge.z(i);return x>=x0&&x<x1&&y>=y0&&y<y1&&z>=z0&&z<z1;},smooth);
    }
    // Sparse lattice in an assembly's own frame. No world-sized array, and
    // cell keys still identify the original block and its placement face.
    RhombicMesh(Map<Integer,MaritimeAge.V> centers,java.util.function.IntFunction<MaritimeAge.Material> material){
        Map<Corner,NetVertex> vertices=new HashMap<>();List<Crossing> crossings=new ArrayList<>();
        Set<Site> occupied=new HashSet<>();for(var c:centers.values())occupied.add(Site.at(c));
        for(var entry:centers.entrySet()){
            int i=entry.getKey();var center=entry.getValue();
            for(int f=0;f<12;f++){
                Site empty=Site.at(point(center,normal(f),1));if(occupied.contains(empty))continue;
                Edge edge=new Edge(Site.at(center),empty,point(center,normal(f),.5),i);
                Corner[] corners=new Corner[4];
                for(int k=0;k<4;k++){
                    Corner key=corner(point(center,FACES[f][k],1));corners[k]=key;
                    vertices.computeIfAbsent(key,unused->new NetVertex()).edges.add(edge);
                }
                crossings.add(new Crossing(i,f,corners,edge));
            }
        }
        finish(vertices,crossings,material,i->true,true);
    }
    void finish(Map<Corner,NetVertex> vertices,List<Crossing> crossings,
                java.util.function.IntFunction<MaritimeAge.Material> material,java.util.function.IntPredicate emit,boolean smooth){
        for(var entry:vertices.entrySet())entry.getValue().resolve(entry.getKey(),material,smooth);
        // Shared geometric relaxation: each vertex has exactly one position even
        // where different materials meet. Retain sharp edges for planar materials.
        var neighborhoods=new IdentityHashMap<MaritimeAge.V,Relax>();
        if(smooth)for(var crossing:crossings){
            var p=positions(vertices,crossing);var traits=material.apply(crossing.cell()).genome.traits;
            for(int k=0;k<4;k++){
                Relax r=neighborhoods.computeIfAbsent(p[k],unused->new Relax());
                r.near.add(p[(k+1)%4]);r.near.add(p[(k+3)%4]);
                r.smooth+=traits.smooth();r.plane+=traits.plane();r.count++;
            }
        }
        var relaxed=new IdentityHashMap<MaritimeAge.V,MaritimeAge.V>();
        for(var entry:neighborhoods.entrySet()){
            var p=entry.getKey();var r=entry.getValue();var sum=new MaritimeAge.V(0,0,0);
            for(var v:r.near)sum=sum.add(v);
            var avg=sum.div(r.near.size());
            double factor=Surface06.relaxation(r.smooth/r.count,r.plane/r.count);
            relaxed.put(p,point(p,subtract(avg,p),factor));
        }
        for(var crossing:crossings){
            int i=crossing.cell(),f=crossing.face();var p=positions(vertices,crossing);
            var a=relaxed.getOrDefault(p[0],p[0]);var b=relaxed.getOrDefault(p[1],p[1]);
            var c=relaxed.getOrDefault(p[2],p[2]);var d=relaxed.getOrDefault(p[3],p[3]);
            accumulate(a,b,c,f);accumulate(a,c,d,f);
            if(!emit.test(i))continue;
            int color=material.apply(i).palette[0];
            netTriangle(a,b,c,color,i,f);netTriangle(a,c,d,color,i,f);
        }
    }
    static final class Relax {
        final Set<MaritimeAge.V> near=Collections.newSetFromMap(new IdentityHashMap<>());
        double smooth,plane;int count;
    }
    static MaritimeAge.V[] positions(Map<Corner,NetVertex> vertices,Crossing crossing){
        var p=new MaritimeAge.V[4];for(int k=0;k<4;k++)p[k]=vertices.get(crossing.corners()[k]).positions.get(crossing.edge());return p;
    }
    void accumulate(MaritimeAge.V a,MaritimeAge.V b,MaritimeAge.V c,int f){
        var n=cross(subtract(b,a),subtract(c,a));if(dot(n,normal(f))<0)n=n.div(-1);
        if(dot(n,n)<1e-18)return;
        for(var p:new MaritimeAge.V[]{a,b,c})normals.merge(p,n,MaritimeAge.V::add);
    }
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    // Compare a seam-crossing bridge against the same cells in one region.
    // Translation is removed before comparing the complete triangle multiset.
    static String vertexKey(MaritimeAge.V p,int ox,int oz){
        return Math.round((p.x()+ox)*1e7)+","+Math.round(p.y()*1e7)+","+Math.round((p.z()+oz)*1e7);
    }
    static void collect(Map<String,Integer> out,RhombicMesh mesh,int ox,int oz){
        for(var t:mesh.triangles){
            check(cell(t.pick())>=0&&cell(t.pick())<MaritimeAge.W*MaritimeAge.H*MaritimeAge.D,"only local pick keys emitted");
            String[] keys={vertexKey(t.a(),ox,oz),vertexKey(t.b(),ox,oz),vertexKey(t.c(),ox,oz)};
            Arrays.sort(keys);out.merge(String.join("/",keys),1,Integer::sum);
        }
    }
    static void seamTest(){
        var interior=new MaritimeAge.World();interior.rhombic=true;
        int a=interior.add(new byte[]{1,2,3},"bridge"),b=interior.add(new byte[]{91,2,19,3},"other");
        int W=MaritimeAge.W,D=MaritimeAge.D;
        var regions=new MaritimeAge.World[2][2];
        for(int z=0;z<2;z++)for(int x=0;x<2;x++)regions[z][x]=new MaritimeAge.World(interior);
        // Cross both region axes, including staggered layers and diagonal
        // contacts near the four-region corner.
        for(int y=5;y<=6;y++)for(int z=D-2;z<=D+1;z++)for(int x=W-3;x<=W+2;x++){
            if(y==6&&(x+z)%3==0)continue;
            int id=(x+z+y)%2==0?a:b;
            regions[z/D][x/W].cells.set(MaritimeAge.idx(x%W,y,z%D),id);
            interior.cells.set(MaritimeAge.idx(x-W+16,y,z-D+16),id);
        }
        var expected=new TreeMap<String,Integer>();collect(expected,new RhombicMesh(interior),W-16,D-16);
        var actual=new TreeMap<String,Integer>();int separate=0;
        for(int rz=0;rz<2;rz++)for(int rx=0;rx<2;rx++){
            var region=regions[rz][rx];int ox=rx*W,oz=rz*D;
            separate+=new RhombicMesh(region).triangles.size();
            Cells lookup=(x,y,z)->{
                int gx=x+ox,gz=z+oz;
                if(gx<0||gx>=2*W||gz<0||gz>=2*D||y<0||y>=MaritimeAge.H)return 0;
                return regions[gz/D][gx/W].get(gx%W,y,gz%D);
            };
            // Same sixteen-cell subdivision as the GPU, including chunks
            // within each region, not just the full-region constructor.
            for(int z=0;z<D;z+=16)for(int x=0;x<W;x+=16)
                collect(actual,new RhombicMesh(region,x,z,Math.min(W,x+16),Math.min(D,z+16),lookup),ox,oz);
        }
        check(actual.equals(expected),"cross-region meshes equal single-lattice surface");
        check(separate>actual.values().stream().mapToInt(Integer::intValue).sum(),"unshared region meshes create redundant boundary faces");
        System.out.println("Cross-region Surface Nets seam test passed.");
    }
    static void sectionTest(){
        var w=new MaritimeAge.World();w.rhombic=true;
        int a=w.add(new byte[]{3,11,9},"one"),b=w.add(new byte[]{8,41,6},"two");
        // Mixed shapes cross three section axes, including an internal void.
        for(int y=13;y<=19;y++)for(int z=13;z<=19;z++)for(int x=13;x<=19;x++){
            if((x==16&&y==16)||(x+y+z)%9==0)continue;
            w.cells.set(MaritimeAge.idx(x,y,z),(x+z+y)%2==0?a:b);
        }
        Cells lookup=(x,y,z)->MaritimeAge.inside(x,y,z)?w.get(x,y,z):0;
        var expected=new TreeMap<String,Integer>();collect(expected,new RhombicMesh(w),0,0);
        var actual=new TreeMap<String,Integer>();
        for(int y=0;y<32;y+=16)for(int z=0;z<32;z+=16)for(int x=0;x<32;x+=16){
            var m=new RhombicMesh(w,x,y,z,x+16,y+16,z+16,lookup);collect(actual,m,0,0);
            for(var t:m.triangles){int i=cell(t.pick());
                check(MaritimeAge.x(i)/16==x/16&&MaritimeAge.y(i)/16==y/16&&MaritimeAge.z(i)/16==z/16,"section owns its pick keys");
            }
        }
        check(!expected.isEmpty()&&actual.equals(expected),"3D section meshes equal whole-world surface");
        System.out.println("Three-axis Surface Nets section test passed.");
    }
    public static void main(String[] args){
        sectionTest();
        var w=new MaritimeAge.World();int id=w.add(new byte[]{1},"test");
        for(int y=5;y<=6;y++){
            int i=MaritimeAge.idx(10,y,10);var c=center(i);
            for(int f=0;f<12;f++){
                int j=neighbor(i,f);var d=center(j);
                check(Math.abs(dot(normal(f),normal(f))-1)<1e-9,"unit neighbor");
                check(Math.abs(d.x()-c.x()-normal(f).x())<1e-9&&Math.abs(d.y()-c.y()-normal(f).y())<1e-9&&Math.abs(d.z()-c.z()-normal(f).z())<1e-9,"neighbor position");
                int back=-1;for(int k=0;k<12;k++)if(neighbor(j,k)==i)back=k;
                check(back>=0,"reciprocal neighbor");
                for(var p:FACES[f]){
                    var a=point(c,p,1);boolean shared=false;
                    for(var q:FACES[back]){
                        var b=point(d,q,1);
                        if(Math.abs(a.x()-b.x())+Math.abs(a.y()-b.y())+Math.abs(a.z()-b.z())<1e-8)shared=true;
                    }
                    check(shared,"shared face vertices");
                }
                w.cells.set(i,id);check(new RhombicMesh(w).triangles.size()==24,"single cell");
                w.cells.set(j,id);check(new RhombicMesh(w).triangles.size()==44,"internal face removed");
                w.cells.set(i,0);w.cells.set(j,0);
            }
        }
        // A horizontal slab must produce a horizontal net, not a sawtooth.
        for(int z=8;z<=16;z++)for(int x=8;x<=16;x++)w.cells.set(MaritimeAge.idx(x,5,z),id);
        int flat=0;
        for(var t:new RhombicMesh(w).triangles){
            int i=cell(t.pick());
            if(MaritimeAge.x(i)<10||MaritimeAge.x(i)>14||MaritimeAge.z(i)<10||MaritimeAge.z(i)>14||!upper(face(t.pick())))continue;
            for(var p:new MaritimeAge.V[]{t.a(),t.b(),t.c()})check(Math.abs(p.y()-6*H)<1e-9,"flat upper surface");
            flat++;
        }
        check(flat==25*8,"all interior top faces present");
        System.out.println("Rhombic lattice and flat Surface Nets tests passed: "+flat+" horizontal triangles.");
        seamTest();
    }
}
