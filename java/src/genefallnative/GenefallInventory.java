package genefallnative;
import capabilities.Genefall.*;
import java.util.*;

/** MaritimeInventory, habitation f851862d: adapted slot reconciliation,
 * stacking, cursor split/swap and quick-move. World owns all quantities. */
final class GenefallInventory {
    static final int TOOL=1,MATERIAL=2,SEED=3,LIMIT=512,TOOLS=5,SUPPLIES=10,HOTBAR=15,PAGE=30;
    record Item(int kind,int a){}
    record Stack(Item item,int count){}
    final ArrayList<Stack> slots=new ArrayList<>();
    Stack cursor;int origin=-1,selected=TOOLS,tool=1,page;
    GenefallInventory(){grow();}
    void grow(){int n=slots.isEmpty()?HOTBAR+PAGE:PAGE;while(n-->0)slots.add(null);}
    int pages(){return (slots.size()-HOTBAR)/PAGE;}

    static Item tool(int id){return new Item(TOOL,id);}
    void sync(World w){
        if(cursor!=null)return;
        Map<Item,Integer> wanted=new LinkedHashMap<>();
        wanted.put(tool(1),1);wanted.put(tool(2),1);
        for(Stock s:w.stacks())wanted.merge(new Item(MATERIAL,s.gene()),s.count(),Integer::sum);
        for(Stock s:w.seedInventory())if(s.count()>0)wanted.put(new Item(SEED,s.gene()),s.count());
        Map<Item,Integer> have=new HashMap<>();
        for(Stack s:slots)if(s!=null)have.merge(s.item,s.count,Integer::sum);
        trim(selected,wanted,have);for(int i=slots.size()-1;i>=0;i--)if(i!=selected)trim(i,wanted,have);
        for(var e:wanted.entrySet()){int missing=e.getValue()-have.getOrDefault(e.getKey(),0);if(missing>0)add(new Stack(e.getKey(),missing));}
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

    void selectTool(int index){Stack s=slots.get(Math.floorMod(index,TOOLS));if(s!=null)tool=s.item.a;}
    void scrollTool(int delta){for(int i=1;i<=TOOLS;i++){int index=Math.floorMod(toolSlot()+delta*i,TOOLS);if(slots.get(index)!=null){selectTool(index);return;}}}
    void selectSupply(int index){selected=TOOLS+Math.floorMod(index-TOOLS,SUPPLIES);}
    Item supply(){Stack s=slots.get(selected);return s==null?null:s.item;}
    boolean choose(Item item){
        for(int i=TOOLS;i<slots.size();i++){Stack s=slots.get(i);if(s!=null&&s.item.equals(item)){
            if(i>=HOTBAR){swap(selected,i);i=selected;}selectSupply(i);return true;
        }}return false;
    }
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

    void finish(World w){
        if(cursor!=null){if(origin>=0&&origin<slots.size()&&slots.get(origin)==null&&accepts(origin,cursor))slots.set(origin,cursor);else add(cursor);cursor=null;}
        origin=-1;sync(w);
    }
}
