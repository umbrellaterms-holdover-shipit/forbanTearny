package maritime;

import java.nio.*;
import java.util.*;
import java.util.function.IntFunction;

/** CPU-only section preparation. A job owns its bounded occupancy copy and
 * references only immutable material records, never a live World or tile. */
final class MeshPrep06 {
    static final int SIDE=Cells06.PAGE+2*(RhombicMesh.HALO+1);
    record Stamp(Object owner,int section,long revision){
        boolean current(Object candidate,long currentRevision){return owner==candidate&&revision==currentRevision;}
    }
    static final class Snapshot {
        final int region,x,y,z,ox,oy,oz;
        final boolean smooth,surface;
        private final int[] cells;
        private final Map<Integer,MaritimeAge.Material> materials;
        Snapshot(int region,int x,int y,int z,boolean smooth,boolean surface,RhombicMesh.Cells lookup,IntFunction<MaritimeAge.Material> material){
            this.region=region;this.x=x;this.y=y;this.z=z;this.smooth=smooth;this.surface=surface;
            int halo=RhombicMesh.HALO+1;ox=x-halo;oy=y-halo;oz=z-halo;
            cells=surface?new int[SIDE*SIDE*SIDE]:new int[0];
            var found=new HashMap<Integer,MaritimeAge.Material>();
            if(surface)for(int yy=0;yy<SIDE;yy++)for(int zz=0;zz<SIDE;zz++)for(int xx=0;xx<SIDE;xx++){
                int id=oy+yy<0||oy+yy>=MaritimeAge.H?0:lookup.get(ox+xx,oy+yy,oz+zz);
                cells[(yy*SIDE+zz)*SIDE+xx]=id;
                if(id!=0)found.computeIfAbsent(id,material::apply);
            }
            materials=Map.copyOf(found);
        }
        int get(int x,int y,int z){
            x-=ox;y-=oy;z-=oz;
            return !surface||x<0||x>=SIDE||y<0||y>=SIDE||z<0||z>=SIDE?0:cells[(y*SIDE+z)*SIDE+x];
        }
        int pickedId(int key){
            int i=RhombicMesh.cell(key);return get(MaritimeAge.x(i),MaritimeAge.y(i),MaritimeAge.z(i));
        }
        MaritimeAge.Material picked(int key){return materials.get(pickedId(key));}
        int audible(int key){
            int id=pickedId(key);var m=materials.get(id);return m!=null&&m.genome.size>0?id:0;
        }
    }
    record Prepared(RhombicMesh mesh,Render06.Packed render,FloatBuffer collision,Ray06.Index picking,List<WindScene05.Sample> acoustic){}
    static Prepared prepare(Snapshot s){
        if(!s.surface)return new Prepared(null,Render06.pack(new float[0]),null,null,List.of());
        var mesh=new RhombicMesh(s.x,s.y,s.z,Math.min(MaritimeAge.W,s.x+Cells06.PAGE),
            Math.min(MaritimeAge.H,s.y+Cells06.PAGE),Math.min(MaritimeAge.D,s.z+Cells06.PAGE),
            s::get,s.materials::get,s.smooth);
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        if(mesh.triangles.isEmpty())return new Prepared(null,Render06.pack(new float[0]),null,null,List.of());
        var anchor=new MaritimeAge.V(-RegionGrid.x(s.region),0,-RegionGrid.z(s.region));
        return new Prepared(mesh,Render06.pack(pack(mesh.triangles,mesh.normals,s::picked,anchor,false)),collision(mesh.triangles),new Ray06.Index(mesh.triangles),WindScene05.samples(mesh.triangles,s::audible));
    }
    static FloatBuffer collision(List<MaritimeAge.Tri> triangles){
        if(triangles.isEmpty())return null;
        var points=ByteBuffer.allocateDirect(Math.multiplyExact(triangles.size(),36)).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for(var t:triangles)for(var p:new MaritimeAge.V[]{t.a(),t.b(),t.c()})points.put((float)p.x()).put((float)p.y()).put((float)p.z());
        points.flip();return points;
    }
    static float[] pack(List<MaritimeAge.Tri> tris,Map<MaritimeAge.V,MaritimeAge.V> normals,IntFunction<MaritimeAge.Material> material,MaritimeAge.V anchor,boolean assembly){
        float[] data=new float[Math.multiplyExact(tris.size(),54)];int i=0;
        for(var t:tris){
            var face=RhombicMesh.cross(RhombicMesh.subtract(t.b(),t.a()),RhombicMesh.subtract(t.c(),t.a()));
            double len=Math.sqrt(RhombicMesh.dot(face,face));face=len<1e-12?new MaritimeAge.V(0,1,0):face.div(len);
            int c=t.color();double reflect=.03,rough=.9,smooth=0;Texture06.Profile texture=Texture06.NONE;
            if(t.pick()>0){
                var m=material.apply(t.pick());
                if(m!=null){
                    var traits=m.genome.traits;reflect=traits.reflect();rough=traits.rough();smooth=traits.smooth()*(1-traits.plane());
                    if(assembly||RhombicMesh.face(t.pick())!=RhombicMesh.CROP){c=traits.color();texture=m.genome.texture;}
                }
            }else{face=new MaritimeAge.V(0,1,0);reflect=.55;rough=.16;}
            for(var p:new MaritimeAge.V[]{t.a(),t.b(),t.c()}){
                var n=normals==null?face:normals.getOrDefault(p,face);
                double l=Math.sqrt(RhombicMesh.dot(n,n));if(l>1e-12)n=n.div(l);else n=face;
                n=RhombicMesh.point(face,RhombicMesh.subtract(n,face),smooth);
                i=vertex(data,i,p,c,n,reflect,rough,anchor,texture);
            }
        }
        return data;
    }
    static int vertex(float[] a,int i,MaritimeAge.V p,int c,MaritimeAge.V n,double reflect,double rough,MaritimeAge.V anchor,Texture06.Profile texture){
        a[i++]=(float)p.x();a[i++]=(float)p.y();a[i++]=(float)p.z();
        a[i++]=(c>>16&255)/255f;a[i++]=(c>>8&255)/255f;a[i++]=(c&255)/255f;
        a[i++]=(float)n.x();a[i++]=(float)n.y();a[i++]=(float)n.z();
        a[i++]=(float)reflect;a[i++]=(float)rough;
        a[i++]=(float)Texture06.coordinate(p.x(),anchor.x());a[i++]=(float)Texture06.coordinate(p.y(),anchor.y());a[i++]=(float)Texture06.coordinate(p.z(),anchor.z());
        a[i++]=texture.seed();a[i++]=texture.frequency();a[i++]=texture.contrast();a[i++]=texture.grain();
        return i;
    }
    private MeshPrep06(){}
}
