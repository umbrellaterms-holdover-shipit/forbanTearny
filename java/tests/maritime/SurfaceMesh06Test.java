package maritime;

import java.util.*;

/** Same lattice cells, three deliberately contrasting genomes. */
public final class SurfaceMesh06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static byte[] fixture(int mode){
        for(int i=0;i<100_000;i++){
            byte[] data=java.nio.ByteBuffer.allocate(4).putInt(i).array();
            String hash=MaritimeAge.hash(data);
            double s=Surface06.trait(hash,0),p=Surface06.trait(hash,4);
            if(mode==0&&s<.03&&p<.03||mode==1&&s>.97&&p<.03||mode==2&&s<.03&&p>.97)return data;
        }
        throw new AssertionError("No contrasting genome fixture");
    }
    static Set<String> positions(List<MaritimeAge.Tri> triangles){
        var out=new HashSet<String>();
        for(var t:triangles)for(var p:new MaritimeAge.V[]{t.a(),t.b(),t.c()})out.add(RhombicMesh.vertexKey(p,0,0));
        return out;
    }
    static double radius(List<MaritimeAge.Tri> triangles,MaritimeAge.V center){
        double max=0;for(var t:triangles)for(var p:new MaritimeAge.V[]{t.a(),t.b(),t.c()})max=Math.max(max,Physics04.length(Physics04.sub(p,center)));return max;
    }
    public static void main(String[] args){
        var w=new MaritimeAge.World();w.rhombic=true;
        int[] ids={w.add(fixture(0),"faceted"),w.add(fixture(1),"rounded"),w.add(fixture(2),"planar")};
        var meshes=new ArrayList<Set<String>>();var singles=new ArrayList<Double>();
        int cell=MaritimeAge.idx(12,6,12);
        for(int id:ids){
            w.cells.set(cell,id);
            var single=new RhombicMesh(w);
            check(single.triangles.size()==24,"single-cell topology");
            singles.add(radius(single.triangles,RhombicMesh.center(cell)));
            var body=new Physics04.Body(1,Physics04.ZERO);
            body.blocks.add(new Physics04.Block(id,Physics04.ZERO,Physics04.Q.ID));
            var surface=body.surface(w);
            check(surface.triangles().size()==24&&!surface.normals().isEmpty(),"single constructed block uses shared net");
            check(Math.abs(radius(surface.triangles(),Physics04.ZERO)-singles.get(singles.size()-1))<1e-8,"terrain and assembly match");
            for(int z=12;z<15;z++)for(int x=12;x<15;x++)for(int y=6;y<9;y++)w.cells.set(MaritimeAge.idx(x,y,z),id);
            var mesh=new RhombicMesh(w);
            check(!mesh.triangles.isEmpty(),"fixture mesh");
            meshes.add(positions(mesh.triangles));
            w.cells.clear();
        }
        check(singles.get(0)>singles.get(1)+.03,"rounded single cell has a smaller radius");
        check(!meshes.get(0).equals(meshes.get(1))&&!meshes.get(0).equals(meshes.get(2))&&!meshes.get(1).equals(meshes.get(2)),"three distinct geometric surfaces");
        RhombicMesh.seamTest();
        System.out.println("SurfaceMesh06: contrasting materials, isolated blocks and shared seams passed.");
    }
}
