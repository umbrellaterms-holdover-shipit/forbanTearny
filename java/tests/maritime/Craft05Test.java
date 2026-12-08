package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class Craft05Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void stacks(MaritimeInventory v){
        for(var stack:v.slots)if(stack!=null)check(stack.count()>0&&stack.count()<=MaritimeInventory.capacity(stack.item()),"stack bounds");
    }
    static int total(MaritimeInventory v,MaritimeInventory.Item item){
        int n=0;for(var stack:v.slots)if(stack!=null&&stack.item().equals(item))n+=stack.count();return n;
    }
    static List<Integer> counts(MaritimeInventory v,MaritimeInventory.Item item){
        var out=new ArrayList<Integer>();for(var stack:v.slots)if(stack!=null&&stack.item().equals(item))out.add(stack.count());return out;
    }
    public static void main(String[] args)throws Exception{
        check(Boolean.getBoolean("maritime.test")&&System.getProperty("maritime.data")!=null,"isolated data path");
        var w=new MaritimeAge.World();int a=w.add(new byte[]{1},"a"),b=w.add(new byte[]{2,3},"b");
        w.give(a,1200);w.give(b,1024);
        var v=new MaritimeInventory();v.sync(w);var c=v.crafting;
        check(counts(v,MaritimeInventory.material(a)).equals(List.of(512,512,176)),"1200 harvest stack split");
        stacks(v);
        int i=MaritimeInventory.TOOLS,j=i+1;
        v.click(i,true,false);v.click(j,false,false);
        check(v.cursor!=null&&v.cursor.count()==256&&v.slots.get(j).count()==512,"full destination rejects merge");
        v.finish(w);
        check(total(v,MaritimeInventory.material(a))==1200,"cursor conserved");
        v.selectSupply(i);v.insert(w);check(v.parentA==a,"seed machine reservation");
        c.selectRecipe(2,v,w); // panel: three surface + one frame
        c.assign(a,512,v,w);c.activeRole=1;c.assign(a,512,v,w);
        check(c.maximum()==170&&c.reserved(a)==1024,"same material in separate roles");
        check(total(v,MaritimeInventory.material(a))==175,"seed and crafting reservations");
        int id=c.craft(170,v,w);check(w.count(a)==520&&c.stock.get(id)==170,"aggregate material consumption");
        check(c.part(id).ingredients().size()==2&&c.part(id).mass(w)==4,"exact material composition");
        c.clear();v.sync(w);check(total(v,MaritimeInventory.material(a))==519,"unused reservations returned");
        c.dismantle(id,170,v,w);check(w.count(a)==1200&&!c.stock.containsKey(id),"dismantle conserves matter");
        c.selectRecipe(2,v,w);c.assign(a,512,v,w);c.activeRole=1;c.assign(b,512,v,w);
        int different=c.craft(128,v,w);check(different!=id&&c.part(different).mass(w)==5,"ordered component identities");
        c.clear();v.sync(w);
        // Create more than 512 identical parts across many crafts.
        w.give(a,3000);c.selectRecipe(0,v,w);int post=0;
        for(int k=0;k<3;k++){c.assign(a,512,v,w);post=c.craft(256,v,w);}
        var postStacks=counts(v,MaritimeInventory.component(post));postStacks.sort(Comparator.reverseOrder());
        check(postStacks.equals(List.of(512,256)),"component stack overflow");
        stacks(v);
        int rawA=w.count(a),rawB=w.count(b);
        Path save=Files.createTempFile("craft05",".save");
        try{
            v.save(save);var r=MaritimeInventory.load(save,w);
            check(r.slots.equals(v.slots)&&r.crafting.parts.equals(c.parts)&&r.crafting.stock.equals(c.stock),"composite save round trip");
            r.crafting.dismantle(different,128,r,w);
            check(w.count(a)==rawA+384&&w.count(b)==rawB+128,"saved original quantities");
            // Legacy oversized layout migration.
            try(var o=new DataOutputStream(Files.newOutputStream(save))){
                o.writeInt(0x4D414935);for(int n:new int[]{5,1,a,0,0,0,0,0,45})o.writeInt(n);
                for(int k=0;k<45;k++){if(k==5){o.writeInt(2);o.writeInt(a);o.writeInt(0);o.writeInt(w.count(a));}else o.writeInt(0);}
            }
            var migrated=MaritimeInventory.load(save,w);stacks(migrated);
            check(total(migrated,MaritimeInventory.material(a))==w.count(a),"oversized legacy stack migration");
        }finally{Files.deleteIfExists(save);}
        System.out.println("Craft05: stack limits, reservations, composition identity, manufacturing, dismantling and persistence passed.");
    }
}
