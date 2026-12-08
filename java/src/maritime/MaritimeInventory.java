package maritime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Inventory layout over World.stock and World.seeds. Counts remain authoritative in World. */
final class MaritimeInventory {
    static final int TOOL=1, MATERIAL=2, SEED=3, COMPONENT=4, LIMIT=512, TOOLS=5, SUPPLIES=10, HOTBAR=TOOLS+SUPPLIES, PAGE=30;
    static final Path FILE=Path.of("world.ma1.inventory");
    record Item(int kind,int a,int b) {}
    record Stack(Item item,int count) {}
    final Craft05 crafting=new Craft05();
    final ArrayList<Stack> slots=new ArrayList<>();
    Stack cursor;
    int origin=-1, selected=TOOLS, tool=1, material, parentA,parentB,page;
    Item seed;
    MaritimeInventory(){grow();}
    void grow(){int n=slots.isEmpty()?HOTBAR+PAGE:PAGE;while(n-->0)slots.add(null);}
    int pages(){return (slots.size()-HOTBAR)/PAGE;}
    int available(MaritimeAge.World w,int id){
        return unreserved(w,id)-crafting.reserved(id);
    }
    int unreserved(MaritimeAge.World w,int id){
        return w.count(id)-(parentA==id&&id!=0?1:0)-(parentB==id&&id!=0?1:0);
    }
    void validateParents(MaritimeAge.World w){
        if(parentA<1||parentA>=w.materials.size()||w.count(parentA)<1)parentA=0;
        if(parentB<1||parentB>=w.materials.size()||w.count(parentB)<(parentA==parentB?2:1))parentB=0;
        if(parentA==0){parentA=parentB;parentB=0;}
    }
    static Item component(int id){return new Item(COMPONENT,id,0);}
    static Item tool(int id){return new Item(TOOL,id,0);}
    static Item material(int id){return new Item(MATERIAL,id,0);}
    static Item seed(MaritimeAge.Seed s){return new Item(SEED,s.a(),s.b());}
    void sync(MaritimeAge.World w){
        if(cursor!=null)throw new IllegalStateException("Return cursor stack before syncing");
        validateParents(w);crafting.pruneMissing(w);
        Map<Item,Integer> wanted=new LinkedHashMap<>();
        for(int i=1;i<=TOOLS;i++)wanted.put(tool(i),1);
        for(int id:w.stock.keySet())if(available(w,id)>0)wanted.put(material(id),available(w,id));
        for(var s:w.seeds)wanted.merge(seed(s),1,Integer::sum);
        for(var e:crafting.stock.entrySet())wanted.put(component(e.getKey()),e.getValue());
        // Keep existing positions and splits; remove only quantities no longer owned.
        Map<Item,Integer> have=new HashMap<>();
        for(Stack s:slots)if(s!=null)have.merge(s.item,s.count,Integer::sum);
        if(selected>=0&&selected<slots.size())trim(selected,wanted,have);
        for(int i=slots.size()-1;i>=0;i--)if(i!=selected)trim(i,wanted,have);
        for(var e:wanted.entrySet()){
            int missing=e.getValue()-have.getOrDefault(e.getKey(),0);
            if(missing>0)add(new Stack(e.getKey(),missing));
        }
        // Old layouts can contain oversized stacks; split only after
        // reconciling with authoritative ownership.
        var overflow=new ArrayList<Stack>();
        for(int i=TOOLS;i<slots.size();i++){
            Stack stack=slots.get(i);
            if(stack!=null&&stack.count>LIMIT){slots.set(i,new Stack(stack.item,LIMIT));overflow.add(new Stack(stack.item,stack.count-LIMIT));}
        }
        for(Stack stack:overflow)add(stack);
        ensure(w);
    }
    void trim(int i,Map<Item,Integer> wanted,Map<Item,Integer> have){
        Stack s=slots.get(i);if(s==null)return;
        int excess=have.getOrDefault(s.item,0)-wanted.getOrDefault(s.item,0);
        if(excess<=0)return;
        int take=Math.min(s.count,excess);
        slots.set(i,take==s.count?null:new Stack(s.item,s.count-take));
        have.put(s.item,have.get(s.item)-take);
    }
    static boolean accepts(int i,Stack s){return s==null||(i<TOOLS)==(s.item.kind==TOOL);}
    int toolSlot(){for(int i=0;i<TOOLS;i++){Stack s=slots.get(i);if(s!=null&&s.item.equals(tool(tool)))return i;}return -1;}
    boolean swap(int i,int j){
        if(i<0||j<0||i>=slots.size()||j>=slots.size())return false;
        Stack a=slots.get(i),b=slots.get(j);if(!accepts(i,b)||!accepts(j,a))return false;
        slots.set(i,b);slots.set(j,a);return true;
    }
    static int capacity(Item item){return item.kind==TOOL?1:LIMIT;}
    void add(Stack s){
        int start=s.item.kind==TOOL?0:TOOLS,end=s.item.kind==TOOL?TOOLS:slots.size(),left=s.count,limit=capacity(s.item);
        for(int i=start;i<end&&left>0;i++){
            Stack t=slots.get(i);
            if(t!=null&&t.item.equals(s.item)&&t.count<limit){
                int n=Math.min(left,limit-t.count);slots.set(i,new Stack(t.item,t.count+n));left-=n;
            }
        }
        for(int i=start;i<end&&left>0;i++)if(slots.get(i)==null){
            int n=Math.min(left,limit);slots.set(i,new Stack(s.item,n));left-=n;
        }
        if(left>0&&s.item.kind==TOOL)throw new IllegalStateException("Tool row full");
        while(left>0){int i=slots.size();grow();for(int j=i;j<slots.size()&&left>0;j++){
            int n=Math.min(left,limit);slots.set(j,new Stack(s.item,n));left-=n;
        }}
    }
    int selectedComponent(){Stack s=slots.get(selected);return s!=null&&s.item.kind==COMPONENT?s.item.a:0;}
    void ensure(MaritimeAge.World w){
        if(material!=0&&available(w,material)<=0)material=0;
        if(seedIndex(w)<0)seed=null;
        if(toolSlot()<0){for(int i=0;i<TOOLS;i++)if(slots.get(i)!=null){tool=slots.get(i).item.a;break;}}
        Stack supply=slots.get(selected);
        if(supply==null||supply.item.kind!=MATERIAL||supply.item.a!=material)material=0;
        if(supply==null||!supply.item.equals(seed))seed=null;
    }
    int seedIndex(MaritimeAge.World w){
        if(seed==null)return -1;
        for(int i=0;i<w.seeds.size();i++)if(seed.equals(seed(w.seeds.get(i))))return i;
        return -1;
    }
    // A tool choice never changes the selected supply, or vice versa.
    void selectTool(int index){
        Stack s=slots.get(Math.floorMod(index,TOOLS));if(s!=null)tool=s.item.a;
    }
    void scrollTool(int delta){selectTool((toolSlot()<0?0:toolSlot())+delta);}
    void selectSupply(int index){
        selected=TOOLS+Math.floorMod(index-TOOLS,SUPPLIES);
        Stack s=slots.get(selected);material=0;seed=null;
        if(s!=null&&s.item.kind==MATERIAL)material=s.item.a;
        if(s!=null&&s.item.kind==SEED)seed=s.item;
    }
    void scrollSupply(int delta){selectSupply(selected+delta);}
    void select(int index){int i=Math.floorMod(index,HOTBAR);if(i<TOOLS)selectTool(i);else selectSupply(i);}
    void insert(MaritimeAge.World w){
        if(parentB!=0)throw new IllegalStateException("Machine full. Right click to produce a seed, R to unload.");
        if(material==0||available(w,material)<=0)throw new IllegalStateException("Select a material in the hotbar.");
        if(parentA==0)parentA=material;else parentB=material;
        sync(w);
    }
    void produce(MaritimeAge.World w){
        if(parentA==0||parentB==0)throw new IllegalStateException("Insert two parent materials first.");
        w.makeSeed(parentA,parentB);parentA=parentB=0;sync(w);
    }
    void unload(MaritimeAge.World w){parentA=parentB=0;sync(w);}
    void click(int i,boolean right,boolean shift){
        if(i<0||i>=slots.size())return;
        Stack s=slots.get(i);
        if(shift&&cursor==null){quickMove(i);return;}
        if(cursor==null){
            if(s==null)return;
            int n=right?(s.count/2+s.count%2):s.count;
            cursor=new Stack(s.item,n);origin=i;
            slots.set(i,n==s.count?null:new Stack(s.item,s.count-n));return;
        }
        if(!accepts(i,cursor))return;
        if(s==null||s.item.equals(cursor.item)){
            int n=Math.min(right?1:cursor.count,capacity(cursor.item)-(s==null?0:s.count));
            if(n<=0)return;
            slots.set(i,new Stack(cursor.item,(s==null?0:s.count)+n));
            cursor=n==cursor.count?null:new Stack(cursor.item,cursor.count-n);
        }else if(!right){slots.set(i,cursor);cursor=s;origin=i;}
    }
    void quickMove(int i){
        Stack s=slots.get(i);if(s==null||i<TOOLS)return;
        int start=i<HOTBAR?HOTBAR:TOOLS,end=i<HOTBAR?slots.size():HOTBAR,left=s.count;
        for(int j=start;j<end&&left>0;j++){
            Stack t=slots.get(j);
            if(t!=null&&t.item.equals(s.item)&&t.count<LIMIT){
                int n=Math.min(left,LIMIT-t.count);slots.set(j,new Stack(t.item,t.count+n));left-=n;
            }
        }
        for(int j=start;j<end&&left>0;j++)if(slots.get(j)==null){
            int n=Math.min(left,LIMIT);slots.set(j,new Stack(s.item,n));left-=n;
        }
        if(left>0&&i<HOTBAR){int j=slots.size();grow();slots.set(j,new Stack(s.item,left));left=0;}
        slots.set(i,left==0?null:new Stack(s.item,left));
    }
    void finish(MaritimeAge.World w){
        if(cursor!=null){
            if(origin>=0&&origin<slots.size()&&slots.get(origin)==null&&accepts(origin,cursor))slots.set(origin,cursor);
            else add(cursor);
            cursor=null;
        }
        origin=-1;sync(w);selectSupply(selected);ensure(w);
    }
    void save(Path path)throws IOException{
        if(cursor!=null)throw new IOException("Inventory cursor not returned");
        Path tmp=path.resolveSibling(path.getFileName()+".tmp");
        try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))){
            o.writeInt(0x4D414936);o.writeInt(selected);o.writeInt(tool);o.writeInt(material);
            o.writeInt(parentA);o.writeInt(parentB);o.writeInt(page);
            o.writeInt(seed==null?0:seed.a);o.writeInt(seed==null?0:seed.b);
            o.writeInt(slots.size());
            for(Stack s:slots){o.writeInt(s==null?0:s.item.kind);if(s!=null){o.writeInt(s.item.a);o.writeInt(s.item.b);o.writeInt(s.count);}}
            crafting.write(o);
        }
        try{Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
    }
    static MaritimeInventory load(Path path,MaritimeAge.World w){
        MaritimeInventory v=new MaritimeInventory();
        boolean compositeFormat=false,knownLegacy=false;
        if(Files.exists(path))try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))){
            int version=in.readInt();boolean legacy=version==0x4D414932,mixed=version==0x4D414934;compositeFormat=version==0x4D414936;knownLegacy=legacy||mixed||version==0x4D414935;if(!knownLegacy&&!compositeFormat)throw new IOException("Inventory version");
            int oldHotbar=legacy?9:mixed?20:HOTBAR,oldPage=legacy?27:PAGE;
            int oldSelected=Math.floorMod(in.readInt(),oldHotbar);v.selected=TOOLS;v.tool=Math.max(1,Math.min(TOOLS,in.readInt()));v.material=in.readInt();
            v.parentA=in.readInt();v.parentB=in.readInt();v.page=in.readInt();
            int a=in.readInt(),b=in.readInt();if(a>0&&b>0)v.seed=new Item(SEED,a,b);
            int n=in.readInt();
            if(n<oldHotbar+oldPage||n>100000||(n-oldHotbar)%oldPage!=0)throw new IOException("Inventory size");
            v.slots.clear();Map<Item,Integer> totals=new HashMap<>();
            for(int i=0;i<n;i++){
                int kind=in.readInt();
                if(kind==0){v.slots.add(null);continue;}
                a=in.readInt();b=in.readInt();int count=in.readInt();
                if(kind<TOOL||kind>(compositeFormat?COMPONENT:SEED)||a<=0||count<=0||(kind==TOOL&&(a>TOOLS||count!=1)))throw new IOException("Inventory stack");
                Item item=new Item(kind,a,b);totals.merge(item,count,Math::addExact);
                v.slots.add(new Stack(item,count));
            }
            if(compositeFormat){
                v.crafting.read(in,w);
                for(Stack stack:v.slots)if(stack!=null&&stack.item.kind==COMPONENT&&(stack.item.a>=v.crafting.parts.size()||stack.item.b!=0))throw new IOException("Invalid component stack");
                if(in.read()!=-1)throw new IOException("Unexpected inventory data");
            }
            if(legacy||mixed){
                // Preserve tool order, hotbar supplies first, then old bag
                // stacks (including splits). Never discard overflow.
                var old=new ArrayList<>(v.slots);Stack preferred=old.get(oldSelected);
                if(preferred==null||preferred.item.kind==TOOL){
                    Item wanted=v.tool==2?v.seed:v.material>0?material(v.material):null;
                    preferred=null;for(Stack stack:old)if(stack!=null&&stack.item.equals(wanted)){preferred=stack;break;}
                }
                v.slots.clear();v.grow();int ti=0,si=TOOLS;
                var seen=new HashSet<Item>();
                for(Stack stack:old)if(stack!=null&&stack.item.kind==TOOL&&seen.add(stack.item))v.slots.set(ti++,stack);
                for(Stack stack:old)if(stack!=null&&stack.item.kind!=TOOL){
                    if(si>=v.slots.size())v.grow();v.slots.set(si,stack);
                    if(stack==preferred){
                        if(si<HOTBAR)v.selected=si;
                        else{v.swap(HOTBAR-1,si);v.selected=HOTBAR-1;}
                    }
                    si++;
                }
            }else{
                v.selected=TOOLS+Math.floorMod(oldSelected-TOOLS,SUPPLIES);
                for(int i=0;i<v.slots.size();i++)if(!accepts(i,v.slots.get(i)))throw new IOException("Inventory row type");
            }
            v.page=Math.max(0,Math.min(v.pages()-1,v.page));
            if(v.material<0||v.material>=w.materials.size())v.material=0;
            if(legacy||mixed)v.selectSupply(v.selected);
            v.sync(w);return v;
        }catch(IOException|RuntimeException e){
            // In v6 this file also owns crafted matter. Never silently reset it.
            if(!knownLegacy)throw new IllegalStateException("Cannot restore inventory: "+path,e);
            System.err.println("Inventory layout reset: "+e.getMessage());v=new MaritimeInventory();
        }
        v.sync(w);return v;
    }
    static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
    public static void main(String[] args)throws Exception{
        var w=new MaritimeAge.World();int a=w.add(new byte[]{1},"a"),b=w.add(new byte[]{2},"b");
        w.give(a,8);w.give(b,3);
        var v=new MaritimeInventory();v.sync(w);
        check(v.slots.get(0).item.equals(tool(1))&&v.slots.get(TOOLS).count==8,"initial rows");
        v.selectTool(3);v.selectSupply(TOOLS);check(v.tool==4&&v.material==a,"independent selection");
        v.scrollSupply(1);check(v.tool==4&&v.material==b,"scroll supplies");v.scrollTool(1);check(v.tool==5&&v.material==b,"scroll tools");
        check(!v.swap(0,TOOLS),"reject mixed swap");
        v.click(0,false,false);v.click(TOOLS,false,false);check(v.cursor!=null&&v.cursor.item.kind==TOOL,"reject tool in supplies");
        v.click(1,false,false);v.finish(w);check(v.slots.get(1).item.equals(tool(1))&&v.slots.get(0).item.equals(tool(2)),"tool reorder");
        v.click(TOOLS,true,false);check(v.cursor.count==4&&v.slots.get(TOOLS).count==4,"split");
        v.click(0,false,false);check(v.cursor.count==4&&v.slots.get(0).item.kind==TOOL,"reject material in tool row");
        v.click(HOTBAR,true,false);v.finish(w);check(v.cursor==null&&w.count(a)==8,"no lost material");
        v.selectTool(2);v.selectSupply(TOOLS);v.insert(w);check(v.available(w,a)==7&&w.count(a)==8,"reserve");
        v.selectSupply(TOOLS+1);v.insert(w);v.produce(w);
        check(w.count(a)==7&&w.count(b)==2&&w.seeds.size()==1,"seed consumes two parents");
        int seedSlot=-1;for(int j=TOOLS;j<HOTBAR;j++)if(v.slots.get(j)!=null&&v.slots.get(j).item.kind==SEED)seedSlot=j;
        check(seedSlot>=0,"seed in supply row");v.selectSupply(seedSlot);check(v.tool==3&&v.seedIndex(w)==0&&v.material==0,"seed does not switch tool");
        v.selectTool(0);check(v.tool==2&&v.seedIndex(w)==0,"pitchfork retains seed");
        v.selectTool(2);v.selectSupply(TOOLS);v.insert(w);v.unload(w);check(v.available(w,a)==7,"unload");
        v.click(TOOLS,false,true);check(v.slots.get(TOOLS)==null,"quick move");
        v.finish(w);
        Path p=Files.createTempFile("maritime-inventory",".save");
        try{v.save(p);var r=load(p,w);check(r.slots.equals(v.slots)&&r.tool==v.tool&&r.selected==v.selected,"layout roundtrip");}
        finally{Files.deleteIfExists(p);}
        System.out.println("Independent tool/supply row, reorder, type constraints, selection and inventory tests passed.");
    }
}
