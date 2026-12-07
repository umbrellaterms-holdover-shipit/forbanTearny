import capabilities.Genefall;
import java.util.*;
public final class GenefallTest {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    public static void main(String[] args){
        for(double yaw:new double[]{0,Math.PI/2,-Math.PI/2,2.6}){
            var f=new Genefall.V(Math.sin(yaw),0,Math.cos(yaw));
            var r=f.cross(new Genefall.V(0,1,0));
            check(Genefall.moveVector(yaw,1,0,1).dot(r)>.999,"D goes screen right");
            check(Genefall.moveVector(yaw,-1,0,1).dot(r)<-.999,"A goes screen left");
            check(Genefall.moveVector(yaw,0,1,1).dot(f)>.999,"W forward");
            check(Genefall.moveVector(yaw,0,-1,1).dot(f)<-.999,"S backward");
            check(Math.abs(Genefall.moveVector(yaw,1,1,8).length()-8)<1e-8,"normalized diagonal sprint");
            double turn=Genefall.mouseYaw(yaw,10,.0025);
            check(new Genefall.V(Math.sin(turn),0,Math.cos(turn)).dot(r)>0,"mouse right turns right");
        }
        var flat=new Genefall.World(Genefall.starter());check(flat.flat&&Math.abs(flat.surface(0,0)-flat.surface(999,-888))<.01,"flat default");
        check(flat.chunk(new Genefall.Key(0,0)).faces().stream().noneMatch(f->f.rgb()==0x427d8e),"no river");
        int count=flat.seedAmount(0);check(flat.craftSeeds(0,0,0,1)==1,"seed craft");check(flat.seedAmount(0)==count-2&&flat.pool.genes.size()>1,"two parents consumed, offspring registered");
        var fruitA=Genefall.FruitForm.of(Genefall.starter());var fruitB=Genefall.FruitForm.of(new byte[]{7,23,71,94});check(!fruitA.equals(fruitB)&&!fruitA.faces(new Genefall.V(0,0,0)).equals(fruitB.faces(new Genefall.V(0,0,0))),"genetic fruit geometry");
        var w=new Genefall.World(Genefall.starter(),false);
        check(w.pool.genes.size()==1,"one founder");
        var c=w.chunk(new Genefall.Key(1,0));check(!c.faces().isEmpty(),"surface nets");
        var snapshot=w.prepare(new Genefall.Key(5,-2));var before=snapshot.mesh();
        double d=w.density(63,19,4);var a=w.pool.root();var b=w.pool.breed(a,a,a,7);
        check(b!=null&&!Arrays.equals(a.bytes(),b.bytes()),"founder mutation");
        check(w.density(63,19,4)==d,"frozen geography");
        check(before.equals(snapshot.mesh()),"snapshot independent of live gene pool");
        check(before.equals(w.prepare(before.key()).mesh()),"pinned provinces");
        w.accept(before);check(w.cached(before.key()).equals(before),"owner accepts snapshot");
        var k=new Genefall.Key(1,0);check(w.plant(100,10,b),"plant");
        var t=w.forests.get(k).get(w.forests.get(k).size()-1);t.age=40;t.nextFruit=0;
        w.tick(1,List.of(k));check(!w.fruits.get(k).isEmpty()&&w.seedCount>0,"fruit and genetic activity");
        check(Arrays.stream(Genefall.SEED_COUNTS).average().orElseThrow()>4,"mean target");
        var fruit=w.fruits.get(k).get(0);fruit.y=fruit.floor;int old=w.seedInventory().stream().mapToInt(Genefall.Stock::count).sum();
        int picked=w.harvest(fruit.x,fruit.z,false,List.of(k));check(picked==fruit.seeds.size(),"all fruit seeds collected");
        check(w.seedInventory().stream().mapToInt(Genefall.Stock::count).sum()==old+picked,"seed counts");
        var cell=Genefall.Cell.near(new Genefall.V(100,w.surface(100,10)-8,10));
        while(!w.solid(cell)&&cell.y()>-5)cell=new Genefall.Cell(cell.x(),cell.y()-1,cell.z());
        var ready=Set.of(Genefall.World.key(cell.point().x(),cell.point().z()));
        var eye=cell.point().add(new Genefall.V(0,20,0));var normal=new Genefall.V(0,1,0);
        var editedKey=Genefall.World.key(cell.point().x(),cell.point().z());var oldSnapshot=w.prepare(editedKey);var oldMesh=oldSnapshot.mesh();
        var dig=w.editBrush(cell,eye,normal,false,-1,0,ready);
        check(dig.count()==1&&!w.solid(cell)&&w.amount(dig.gene())==1,"shovel collects exactly one unit");
        check(oldMesh.equals(oldSnapshot.mesh()),"old snapshot unaffected by edit");
        check(w.cached(editedKey)==null,"stale mesh removed");
        var put=w.editBrush(cell,eye,normal,true,dig.gene(),0,ready);
        check(put.count()==1&&w.solid(cell)&&w.amount(dig.gene())==0,"deposit conserves material");
        check(w.revision(k)>0,"edit invalidates terrain");
        var randomSpecimen=flat.registerRandomSpecimen(new byte[]{42,19,83,12,7});
        check(randomSpecimen!=null&&flat.selected().id==randomSpecimen.id&&flat.seedAmount(randomSpecimen.id)==0,"random specimen independent of planting stock");
        System.out.println("GenefallTest passed");
    }
}
