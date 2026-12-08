import capabilities.AtlasSpatial;
import capabilities.KeflexLenses;
import java.util.Arrays;
public final class AtlasSpatialTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        byte[] b={0,(byte)255,(byte)128};byte[] original=b.clone();
        var cloud=AtlasSpatial.generate(AtlasSpatial.Shape.CLOUD,b,0,16);
        check(cloud.values().length==48&&cloud.values()[0]==-1&&cloud.values()[1]==1);
        var walk=AtlasSpatial.generate(AtlasSpatial.Shape.WALK,b,0,16);
        check(walk.values()[3]==-2&&walk.values()[4]==2);
        var terrain=AtlasSpatial.generate(AtlasSpatial.Shape.TERRAIN,b,0,32);
        check(terrain.side()==5&&terrain.values().length==25);
        var vox=AtlasSpatial.generate(AtlasSpatial.Shape.VOLUME,b,0,512);
        check(vox.side()==8&&vox.values().length==512);
        var p=AtlasSpatial.project(1,2,3,0,0);
        check(p.x()==1&&p.y()==2&&p.depth()==3);
        var q=AtlasSpatial.project(1,2,3,.72,-.31);
        check(Math.abs(q.x()*q.x()+q.y()*q.y()+q.depth()*q.depth()-14)<1e-10);
        check(Arrays.equals(b,original));
        for(var lens:new KeflexLenses.Lens[]{KeflexLenses.Lens.SPACE_WALK,KeflexLenses.Lens.SPACE_CLOUD,KeflexLenses.Lens.HEIGHT_FIELD,KeflexLenses.Lens.VOXEL_FIELD}){
            var v=KeflexLenses.evaluate(lens,b,0,64,"");
            check(v.kind()==KeflexLenses.Kind.GRID&&v.y().length>0);
        }
        System.out.println("AtlasSpatialTest passed");
    }
}
