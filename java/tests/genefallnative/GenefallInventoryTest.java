package genefallnative;
import capabilities.Genefall;
public final class GenefallInventoryTest {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static int total(GenefallInventory bag,GenefallInventory.Item item){
        int n=0;for(var s:bag.slots)if(s!=null&&s.item().equals(item))n+=s.count();
        if(bag.cursor!=null&&bag.cursor.item().equals(item))n+=bag.cursor.count();return n;
    }
    public static void main(String[] args){
        var w=new Genefall.World(Genefall.starter());var bag=new GenefallInventory();bag.sync(w);
        var seed=new GenefallInventory.Item(GenefallInventory.SEED,0);int count=w.seedAmount(0);
        check(bag.slots.size()==45&&bag.pages()==1,"Maritime layout");
        check(bag.slots.get(0).item().equals(GenefallInventory.tool(1))&&bag.slots.get(1).item().equals(GenefallInventory.tool(2)),"only implemented tools");
        check(total(bag,seed)==count&&count>0,"initial stock");
        check(bag.choose(seed),"select seed");int origin=bag.selected;
        bag.click(origin,true,false);check(bag.cursor!=null&&total(bag,seed)==count,"split conserves stock");
        bag.click(0,false,false);check(bag.cursor!=null&&bag.slots.get(0).item().kind()==GenefallInventory.TOOL,"tool row rejects supplies");
        bag.click(15,true,false);check(bag.slots.get(15).count()==1&&total(bag,seed)==count,"place one");
        bag.finish(w);check(bag.cursor==null&&total(bag,seed)==count,"return cursor");
        bag.click(15,false,true);check(bag.slots.get(15)==null&&total(bag,seed)==count,"quick move");
        bag.selectTool(1);check(bag.tool==2&&bag.selected==origin,"independent selection");
        bag.scrollTool(1);check(bag.tool==1,"skip empty tool slots");
        bag.sync(w);check(total(bag,seed)==count,"sync conservation");
        System.out.println("GenefallInventoryTest passed");
    }
}
